#include "vulkan_mfsr_engine.h"

#include <android/log.h>
#include <vulkan/vulkan.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include "raw_to_luma_spv.h"
#include "pyramid_down_spv.h"
#include "lk_align_spv.h"
#include "bayer_accum_spv.h"
#include "bayer_resolve_spv.h"
#include "mfsr_accum_spv.h"
#include "mfsr_resolve_spv.h"

#define LOG_TAG "MonoLensVulkan"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace monolens {
namespace {

inline uint32_t divUp(uint32_t a, uint32_t b) {
    return (a + b - 1u) / b;
}

inline VkDeviceSize alignUp16(VkDeviceSize v) {
    return (v + 15ull) & ~15ull;
}

struct MappedRawFile {
    int fd = -1;
    void* ptr = MAP_FAILED;
    size_t size = 0;

    bool openRead(const std::string& path, size_t minBytes) {
        closeFile();
        fd = ::open(path.c_str(), O_RDONLY);
        if (fd < 0) return false;
        struct stat st {};
        if (::fstat(fd, &st) != 0 || static_cast<size_t>(st.st_size) < minBytes) {
            closeFile();
            return false;
        }
        size = static_cast<size_t>(st.st_size);
        ptr = ::mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
        if (ptr == MAP_FAILED) {
            closeFile();
            return false;
        }
        return true;
    }

    void closeFile() {
        if (ptr != MAP_FAILED && size > 0) {
            ::munmap(ptr, size);
        }
        ptr = MAP_FAILED;
        size = 0;
        if (fd >= 0) {
            ::close(fd);
            fd = -1;
        }
    }

    ~MappedRawFile() { closeFile(); }
};

struct VkBuf {
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkDeviceSize size = 0;
    bool hostVisible = false;
};

struct ComputePipe {
    VkDescriptorSetLayout descLayout = VK_NULL_HANDLE;
    VkPipelineLayout pipeLayout = VK_NULL_HANDLE;
    VkPipeline pipeline = VK_NULL_HANDLE;
};

struct PushRawToLuma {
    uint32_t rawW;
    uint32_t rawH;
    uint32_t quadW;
    uint32_t quadH;
    uint32_t cfa;
    float whiteLevel;
    float pad0;
    float pad1;
    float blackLevel[4];
    float wbGains[4];
};

struct PushPyramidDown {
    uint32_t srcW;
    uint32_t srcH;
    uint32_t dstW;
    uint32_t dstH;
};

struct PushLkAlign {
    uint32_t width;
    uint32_t height;
    uint32_t tilesX;
    uint32_t tilesY;
    uint32_t prevTilesX;
    uint32_t prevTilesY;
    uint32_t hasPrev;
    uint32_t iters;
};

struct PushBayerAccum {
    uint32_t rawW;
    uint32_t rawH;
    uint32_t tilesX;
    uint32_t tilesY;
    uint32_t isAnchor;
    float whiteLevel;
    float anchorWeight;
    float pad0;
    float blackLevel[4];
};

struct PushBayerResolve {
    uint32_t rawW;
    uint32_t rawH;
    uint32_t pairW;
    uint32_t reserved;
};

struct PushMfsrAccum {
    uint32_t rawW;
    uint32_t rawH;
    uint32_t outW;
    uint32_t outH;
    uint32_t stripY0;
    uint32_t stripH;
    uint32_t cfa;
    uint32_t scale;
    uint32_t tilesX;
    uint32_t tilesY;
    uint32_t isAnchor;
    float whiteLevel;
    float anchorWeight;
    float sigmaLuma;
    float sigmaSpatial;
    float pad0;
    float blackLevel[4];
};

struct PushMfsrResolve {
    uint32_t outW;
    uint32_t stripH;
    uint32_t pad0;
    uint32_t pad1;
    float wbGains[4];
    float ccmRow0[4];
    float ccmRow1[4];
    float ccmRow2[4];
};

class VulkanComputeRunner {
public:
    ~VulkanComputeRunner() { destroy(); }

    bool init(std::string& err) {
        VkApplicationInfo appInfo {};
        appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        appInfo.pApplicationName = "MonoLensPro";
        appInfo.applicationVersion = VK_MAKE_VERSION(1, 0, 0);
        appInfo.pEngineName = "MonoLensMfsr";
        appInfo.engineVersion = VK_MAKE_VERSION(1, 0, 0);
        appInfo.apiVersion = VK_API_VERSION_1_0;

        VkInstanceCreateInfo instInfo {};
        instInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        instInfo.pApplicationInfo = &appInfo;

        if (vkCreateInstance(&instInfo, nullptr, &instance_) != VK_SUCCESS) {
            err = "vkCreateInstance failed";
            return false;
        }

        uint32_t devCount = 0;
        vkEnumeratePhysicalDevices(instance_, &devCount, nullptr);
        if (devCount == 0) {
            err = "No Vulkan physical devices";
            return false;
        }
        std::vector<VkPhysicalDevice> devs(devCount);
        vkEnumeratePhysicalDevices(instance_, &devCount, devs.data());

        int bestScore = -1;
        for (VkPhysicalDevice d : devs) {
            uint32_t qCount = 0;
            vkGetPhysicalDeviceQueueFamilyProperties(d, &qCount, nullptr);
            std::vector<VkQueueFamilyProperties> qProps(qCount);
            vkGetPhysicalDeviceQueueFamilyProperties(d, &qCount, qProps.data());

            uint32_t foundQ = UINT32_MAX;
            for (uint32_t i = 0; i < qCount; ++i) {
                if ((qProps[i].queueFlags & VK_QUEUE_COMPUTE_BIT) != 0) {
                    foundQ = i;
                    break;
                }
            }
            if (foundQ == UINT32_MAX) continue;

            VkPhysicalDeviceProperties props {};
            vkGetPhysicalDeviceProperties(d, &props);
            int score = 10;
            if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU) score = 100;
            else if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) score = 200;
            else if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU) score = 20;
            else if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU) score = 5;

            if (score > bestScore) {
                bestScore = score;
                physDev_ = d;
                queueFamily_ = foundQ;
                devProps_ = props;
            }
        }

        if (physDev_ == VK_NULL_HANDLE) {
            err = "No compute-capable Vulkan queue found";
            return false;
        }
        vkGetPhysicalDeviceMemoryProperties(physDev_, &memProps_);

        float qPrio = 1.0f;
        VkDeviceQueueCreateInfo qCreate {};
        qCreate.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        qCreate.queueFamilyIndex = queueFamily_;
        qCreate.queueCount = 1;
        qCreate.pQueuePriorities = &qPrio;

        VkDeviceCreateInfo devCreate {};
        devCreate.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        devCreate.queueCreateInfoCount = 1;
        devCreate.pQueueCreateInfos = &qCreate;

        if (vkCreateDevice(physDev_, &devCreate, nullptr, &device_) != VK_SUCCESS) {
            err = "vkCreateDevice failed";
            return false;
        }
        vkGetDeviceQueue(device_, queueFamily_, 0, &queue_);

        VkCommandPoolCreateInfo poolInfo {};
        poolInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        poolInfo.queueFamilyIndex = queueFamily_;
        poolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        if (vkCreateCommandPool(device_, &poolInfo, nullptr, &cmdPool_) != VK_SUCCESS) {
            err = "vkCreateCommandPool failed";
            return false;
        }

        VkCommandBufferAllocateInfo cmdAlloc {};
        cmdAlloc.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        cmdAlloc.commandPool = cmdPool_;
        cmdAlloc.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        cmdAlloc.commandBufferCount = 1;
        if (vkAllocateCommandBuffers(device_, &cmdAlloc, &cmdBuf_) != VK_SUCCESS) {
            err = "vkAllocateCommandBuffers failed";
            return false;
        }

        VkFenceCreateInfo fenceInfo {};
        fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        if (vkCreateFence(device_, &fenceInfo, nullptr, &fence_) != VK_SUCCESS) {
            err = "vkCreateFence failed";
            return false;
        }

        VkDescriptorPoolSize poolSize {};
        poolSize.type = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        poolSize.descriptorCount = 128;

        VkDescriptorPoolCreateInfo descPoolInfo {};
        descPoolInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        descPoolInfo.flags = VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT;
        descPoolInfo.maxSets = 32;
        descPoolInfo.poolSizeCount = 1;
        descPoolInfo.pPoolSizes = &poolSize;
        if (vkCreateDescriptorPool(device_, &descPoolInfo, nullptr, &descPool_) != VK_SUCCESS) {
            err = "vkCreateDescriptorPool failed";
            return false;
        }

        if (!createPipe(pipeRawToLuma_, kShader_raw_to_luma_spv, sizeof(kShader_raw_to_luma_spv), 2, sizeof(PushRawToLuma), err)) return false;
        if (!createPipe(pipePyramidDown_, kShader_pyramid_down_spv, sizeof(kShader_pyramid_down_spv), 2, sizeof(PushPyramidDown), err)) return false;
        if (!createPipe(pipeLkAlign_, kShader_lk_align_spv, sizeof(kShader_lk_align_spv), 4, sizeof(PushLkAlign), err)) return false;
        if (!createPipe(pipeBayerAccum_, kShader_bayer_accum_spv, sizeof(kShader_bayer_accum_spv), 4, sizeof(PushBayerAccum), err)) return false;
        if (!createPipe(pipeBayerResolve_, kShader_bayer_resolve_spv, sizeof(kShader_bayer_resolve_spv), 2, sizeof(PushBayerResolve), err)) return false;
        if (!createPipe(pipeMfsrAccum_, kShader_mfsr_accum_spv, sizeof(kShader_mfsr_accum_spv), 6, sizeof(PushMfsrAccum), err)) return false;
        if (!createPipe(pipeMfsrResolve_, kShader_mfsr_resolve_spv, sizeof(kShader_mfsr_resolve_spv), 3, sizeof(PushMfsrResolve), err)) return false;

        LOGI("Initialized Vulkan Compute on %s", devProps_.deviceName);
        return true;
    }

    bool createBuffer(VkDeviceSize byteSize, bool hostAccessible, VkBuf& outBuf, std::string& err) {
        VkDeviceSize allocSize = alignUp16(std::max<VkDeviceSize>(byteSize, 16ull));
        VkBufferCreateInfo bInfo {};
        bInfo.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        bInfo.size = allocSize;
        bInfo.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        bInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;

        if (vkCreateBuffer(device_, &bInfo, nullptr, &outBuf.buffer) != VK_SUCCESS) {
            err = "vkCreateBuffer failed";
            return false;
        }

        VkMemoryRequirements req {};
        vkGetBufferMemoryRequirements(device_, outBuf.buffer, &req);

        uint32_t memIdx = UINT32_MAX;
        if (hostAccessible) {
            memIdx = findMemoryType(
                req.memoryTypeBits,
                VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT | VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
            );
            if (memIdx == UINT32_MAX) {
                memIdx = findMemoryType(
                    req.memoryTypeBits,
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
                );
            }
            outBuf.hostVisible = true;
        } else {
            memIdx = findMemoryType(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memIdx == UINT32_MAX) {
                memIdx = findMemoryType(
                    req.memoryTypeBits,
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
                );
                outBuf.hostVisible = (memIdx != UINT32_MAX);
            } else {
                outBuf.hostVisible = false;
            }
        }

        if (memIdx == UINT32_MAX) {
            vkDestroyBuffer(device_, outBuf.buffer, nullptr);
            outBuf.buffer = VK_NULL_HANDLE;
            err = "No suitable Vulkan memory type";
            return false;
        }

        VkMemoryAllocateInfo aInfo {};
        aInfo.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        aInfo.allocationSize = req.size;
        aInfo.memoryTypeIndex = memIdx;

        if (vkAllocateMemory(device_, &aInfo, nullptr, &outBuf.memory) != VK_SUCCESS) {
            vkDestroyBuffer(device_, outBuf.buffer, nullptr);
            outBuf.buffer = VK_NULL_HANDLE;
            err = "vkAllocateMemory failed";
            return false;
        }

        if (vkBindBufferMemory(device_, outBuf.buffer, outBuf.memory, 0) != VK_SUCCESS) {
            vkFreeMemory(device_, outBuf.memory, nullptr);
            vkDestroyBuffer(device_, outBuf.buffer, nullptr);
            outBuf.buffer = VK_NULL_HANDLE;
            outBuf.memory = VK_NULL_HANDLE;
            err = "vkBindBufferMemory failed";
            return false;
        }
        outBuf.size = allocSize;
        return true;
    }

    void destroyBuffer(VkBuf& buf) {
        if (device_ == VK_NULL_HANDLE) return;
        if (buf.buffer != VK_NULL_HANDLE) {
            vkDestroyBuffer(device_, buf.buffer, nullptr);
            buf.buffer = VK_NULL_HANDLE;
        }
        if (buf.memory != VK_NULL_HANDLE) {
            vkFreeMemory(device_, buf.memory, nullptr);
            buf.memory = VK_NULL_HANDLE;
        }
        buf.size = 0;
    }

    bool uploadBuffer(const VkBuf& buf, const void* src, size_t bytes) {
        if (!buf.hostVisible || buf.memory == VK_NULL_HANDLE) return false;
        void* mapped = nullptr;
        if (vkMapMemory(device_, buf.memory, 0, VK_WHOLE_SIZE, 0, &mapped) != VK_SUCCESS) {
            return false;
        }
        std::memcpy(mapped, src, bytes);
        vkUnmapMemory(device_, buf.memory);
        return true;
    }

    bool downloadBuffer(const VkBuf& buf, void* dst, size_t bytes) {
        if (!buf.hostVisible || buf.memory == VK_NULL_HANDLE) return false;
        void* mapped = nullptr;
        if (vkMapMemory(device_, buf.memory, 0, VK_WHOLE_SIZE, 0, &mapped) != VK_SUCCESS) {
            return false;
        }
        std::memcpy(dst, mapped, bytes);
        vkUnmapMemory(device_, buf.memory);
        return true;
    }

    bool mapBufferRead(const VkBuf& buf, const void** outPtr) {
        if (!buf.hostVisible || buf.memory == VK_NULL_HANDLE) return false;
        void* mapped = nullptr;
        if (vkMapMemory(device_, buf.memory, 0, VK_WHOLE_SIZE, 0, &mapped) != VK_SUCCESS) {
            return false;
        }
        *outPtr = mapped;
        return true;
    }

    void unmapBuffer(const VkBuf& buf) {
        if (buf.memory != VK_NULL_HANDLE) {
            vkUnmapMemory(device_, buf.memory);
        }
    }

    bool beginCmd() {
        vkResetCommandBuffer(cmdBuf_, 0);
        VkCommandBufferBeginInfo bInfo {};
        bInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        bInfo.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        return vkBeginCommandBuffer(cmdBuf_, &bInfo) == VK_SUCCESS;
    }

    void cmdBarrier() {
        VkMemoryBarrier bar {};
        bar.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
        bar.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        bar.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT;
        vkCmdPipelineBarrier(
            cmdBuf_,
            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            0,
            1, &bar,
            0, nullptr,
            0, nullptr
        );
    }

    template <typename PushT>
    bool cmdDispatch(
        const ComputePipe& pipe,
        const std::vector<VkBuf*>& bindings,
        const PushT& push,
        uint32_t gx,
        uint32_t gy,
        std::vector<VkDescriptorSet>& tempSets
    ) {
        VkDescriptorSetAllocateInfo allocInfo {};
        allocInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        allocInfo.descriptorPool = descPool_;
        allocInfo.descriptorSetCount = 1;
        allocInfo.pSetLayouts = &pipe.descLayout;

        VkDescriptorSet ds = VK_NULL_HANDLE;
        if (vkAllocateDescriptorSets(device_, &allocInfo, &ds) != VK_SUCCESS) {
            return false;
        }
        tempSets.push_back(ds);

        std::vector<VkDescriptorBufferInfo> bufInfos(bindings.size());
        std::vector<VkWriteDescriptorSet> writes(bindings.size());
        for (size_t i = 0; i < bindings.size(); ++i) {
            bufInfos[i].buffer = bindings[i]->buffer;
            bufInfos[i].offset = 0;
            bufInfos[i].range = VK_WHOLE_SIZE;

            writes[i] = {};
            writes[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            writes[i].dstSet = ds;
            writes[i].dstBinding = static_cast<uint32_t>(i);
            writes[i].descriptorCount = 1;
            writes[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            writes[i].pBufferInfo = &bufInfos[i];
        }
        vkUpdateDescriptorSets(device_, static_cast<uint32_t>(writes.size()), writes.data(), 0, nullptr);

        vkCmdBindPipeline(cmdBuf_, VK_PIPELINE_BIND_POINT_COMPUTE, pipe.pipeline);
        vkCmdBindDescriptorSets(cmdBuf_, VK_PIPELINE_BIND_POINT_COMPUTE, pipe.pipeLayout, 0, 1, &ds, 0, nullptr);
        vkCmdPushConstants(cmdBuf_, pipe.pipeLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(PushT), &push);
        vkCmdDispatch(cmdBuf_, gx, gy, 1);
        return true;
    }

    bool submitAndWait(std::vector<VkDescriptorSet>& tempSets, std::string& err) {
        if (vkEndCommandBuffer(cmdBuf_) != VK_SUCCESS) {
            err = "vkEndCommandBuffer failed";
            return false;
        }
        vkResetFences(device_, 1, &fence_);
        VkSubmitInfo sInfo {};
        sInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        sInfo.commandBufferCount = 1;
        sInfo.pCommandBuffers = &cmdBuf_;

        if (vkQueueSubmit(queue_, 1, &sInfo, fence_) != VK_SUCCESS) {
            err = "vkQueueSubmit failed";
            return false;
        }
        // Generous 15s wait per batch (strips typically finish in 10-80 ms)
        VkResult wRes = vkWaitForFences(device_, 1, &fence_, VK_TRUE, 15'000'000'000ull);
        if (!tempSets.empty()) {
            vkFreeDescriptorSets(device_, descPool_, static_cast<uint32_t>(tempSets.size()), tempSets.data());
            tempSets.clear();
        }
        if (wRes != VK_SUCCESS) {
            err = "vkWaitForFences failed";
            return false;
        }
        return true;
    }

    const VkPhysicalDeviceProperties& devProps() const { return devProps_; }

    ComputePipe pipeRawToLuma_;
    ComputePipe pipePyramidDown_;
    ComputePipe pipeLkAlign_;
    ComputePipe pipeBayerAccum_;
    ComputePipe pipeBayerResolve_;
    ComputePipe pipeMfsrAccum_;
    ComputePipe pipeMfsrResolve_;

private:
    uint32_t findMemoryType(uint32_t typeBits, VkMemoryPropertyFlags required) const {
        for (uint32_t i = 0; i < memProps_.memoryTypeCount; ++i) {
            if ((typeBits & (1u << i)) != 0 &&
                (memProps_.memoryTypes[i].propertyFlags & required) == required) {
                return i;
            }
        }
        return UINT32_MAX;
    }

    bool createPipe(
        ComputePipe& outPipe,
        const uint8_t* spvBytes,
        size_t spvSize,
        uint32_t numStorageBindings,
        uint32_t pushSize,
        std::string& err
    ) {
        VkShaderModuleCreateInfo smInfo {};
        smInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
        smInfo.codeSize = spvSize;
        smInfo.pCode = reinterpret_cast<const uint32_t*>(spvBytes);

        VkShaderModule mod = VK_NULL_HANDLE;
        if (vkCreateShaderModule(device_, &smInfo, nullptr, &mod) != VK_SUCCESS) {
            err = "vkCreateShaderModule failed";
            return false;
        }

        std::vector<VkDescriptorSetLayoutBinding> bindings(numStorageBindings);
        for (uint32_t i = 0; i < numStorageBindings; ++i) {
            bindings[i] = {};
            bindings[i].binding = i;
            bindings[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            bindings[i].descriptorCount = 1;
            bindings[i].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        }

        VkDescriptorSetLayoutCreateInfo dslInfo {};
        dslInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        dslInfo.bindingCount = numStorageBindings;
        dslInfo.pBindings = bindings.data();
        if (vkCreateDescriptorSetLayout(device_, &dslInfo, nullptr, &outPipe.descLayout) != VK_SUCCESS) {
            vkDestroyShaderModule(device_, mod, nullptr);
            err = "vkCreateDescriptorSetLayout failed";
            return false;
        }

        VkPushConstantRange pcRange {};
        pcRange.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        pcRange.offset = 0;
        pcRange.size = pushSize;

        VkPipelineLayoutCreateInfo plInfo {};
        plInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        plInfo.setLayoutCount = 1;
        plInfo.pSetLayouts = &outPipe.descLayout;
        plInfo.pushConstantRangeCount = pushSize > 0 ? 1 : 0;
        plInfo.pPushConstantRanges = pushSize > 0 ? &pcRange : nullptr;

        if (vkCreatePipelineLayout(device_, &plInfo, nullptr, &outPipe.pipeLayout) != VK_SUCCESS) {
            vkDestroyShaderModule(device_, mod, nullptr);
            err = "vkCreatePipelineLayout failed";
            return false;
        }

        VkPipelineShaderStageCreateInfo stage {};
        stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        stage.module = mod;
        stage.pName = "main";

        VkComputePipelineCreateInfo cpInfo {};
        cpInfo.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        cpInfo.stage = stage;
        cpInfo.layout = outPipe.pipeLayout;

        VkResult pRes = vkCreateComputePipelines(device_, VK_NULL_HANDLE, 1, &cpInfo, nullptr, &outPipe.pipeline);
        vkDestroyShaderModule(device_, mod, nullptr);
        if (pRes != VK_SUCCESS) {
            err = "vkCreateComputePipelines failed";
            return false;
        }
        return true;
    }

    void destroyPipe(ComputePipe& p) {
        if (device_ == VK_NULL_HANDLE) return;
        if (p.pipeline != VK_NULL_HANDLE) vkDestroyPipeline(device_, p.pipeline, nullptr);
        if (p.pipeLayout != VK_NULL_HANDLE) vkDestroyPipelineLayout(device_, p.pipeLayout, nullptr);
        if (p.descLayout != VK_NULL_HANDLE) vkDestroyDescriptorSetLayout(device_, p.descLayout, nullptr);
        p = {};
    }

    void destroy() {
        if (device_ != VK_NULL_HANDLE) {
            vkDeviceWaitIdle(device_);
            destroyPipe(pipeRawToLuma_);
            destroyPipe(pipePyramidDown_);
            destroyPipe(pipeLkAlign_);
            destroyPipe(pipeBayerAccum_);
            destroyPipe(pipeBayerResolve_);
            destroyPipe(pipeMfsrAccum_);
            destroyPipe(pipeMfsrResolve_);

            if (descPool_ != VK_NULL_HANDLE) vkDestroyDescriptorPool(device_, descPool_, nullptr);
            if (fence_ != VK_NULL_HANDLE) vkDestroyFence(device_, fence_, nullptr);
            if (cmdPool_ != VK_NULL_HANDLE) vkDestroyCommandPool(device_, cmdPool_, nullptr);
            vkDestroyDevice(device_, nullptr);
        }
        if (instance_ != VK_NULL_HANDLE) {
            vkDestroyInstance(instance_, nullptr);
        }
        descPool_ = VK_NULL_HANDLE;
        fence_ = VK_NULL_HANDLE;
        cmdBuf_ = VK_NULL_HANDLE;
        cmdPool_ = VK_NULL_HANDLE;
        device_ = VK_NULL_HANDLE;
        instance_ = VK_NULL_HANDLE;
    }

    VkInstance instance_ = VK_NULL_HANDLE;
    VkPhysicalDevice physDev_ = VK_NULL_HANDLE;
    VkPhysicalDeviceProperties devProps_ {};
    VkPhysicalDeviceMemoryProperties memProps_ {};
    uint32_t queueFamily_ = 0;
    VkDevice device_ = VK_NULL_HANDLE;
    VkQueue queue_ = VK_NULL_HANDLE;
    VkCommandPool cmdPool_ = VK_NULL_HANDLE;
    VkCommandBuffer cmdBuf_ = VK_NULL_HANDLE;
    VkFence fence_ = VK_NULL_HANDLE;
    VkDescriptorPool descPool_ = VK_NULL_HANDLE;
};

void copyStripUprightCropped(
    const uint32_t* srcStrip,
    uint32_t outW,
    uint32_t outH,
    uint32_t stripY0,
    uint32_t stripH,
    int32_t rotDeg,
    bool isFront,
    uint32_t cropLeft,
    uint32_t cropTop,
    uint32_t cropW,
    uint32_t cropH,
    uint8_t* dstPixels,
    uint32_t dstStrideBytes
) {
    const uint32_t rw = (rotDeg == 90 || rotDeg == 270) ? outH : outW;
    const uint32_t cropRight = cropLeft + cropW;
    const uint32_t cropBottom = cropTop + cropH;

    for (uint32_t ly = 0; ly < stripH; ++ly) {
        const uint32_t sy = stripY0 + ly;
        const uint32_t* rowSrc = srcStrip + static_cast<size_t>(ly) * outW;
        for (uint32_t sx = 0; sx < outW; ++sx) {
            uint32_t rx, ry;
            switch (rotDeg) {
                case 90:
                    rx = outH - 1u - sy;
                    ry = sx;
                    break;
                case 180:
                    rx = outW - 1u - sx;
                    ry = outH - 1u - sy;
                    break;
                case 270:
                    rx = sy;
                    ry = outW - 1u - sx;
                    break;
                default:
                    rx = sx;
                    ry = sy;
                    break;
            }
            const uint32_t ux = isFront ? (rw - 1u - rx) : rx;
            const uint32_t uy = ry;
            if (ux >= cropLeft && ux < cropRight && uy >= cropTop && uy < cropBottom) {
                const uint32_t cx = ux - cropLeft;
                const uint32_t cy = uy - cropTop;
                auto* dstRow = reinterpret_cast<uint32_t*>(dstPixels + static_cast<size_t>(cy) * dstStrideBytes);
                dstRow[cx] = rowSrc[sx];
            }
        }
    }
}

} // namespace

VulkanDeviceProbe probeVulkanComputeDevice() {
    VulkanDeviceProbe res;
    VkApplicationInfo appInfo {};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "MonoLensProbe";
    appInfo.apiVersion = VK_API_VERSION_1_0;

    VkInstanceCreateInfo iInfo {};
    iInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    iInfo.pApplicationInfo = &appInfo;

    VkInstance inst = VK_NULL_HANDLE;
    if (vkCreateInstance(&iInfo, nullptr, &inst) != VK_SUCCESS) {
        return res;
    }

    uint32_t count = 0;
    vkEnumeratePhysicalDevices(inst, &count, nullptr);
    if (count > 0) {
        std::vector<VkPhysicalDevice> devs(count);
        vkEnumeratePhysicalDevices(inst, &count, devs.data());
        int bestScore = -1;
        for (VkPhysicalDevice d : devs) {
            uint32_t qCount = 0;
            vkGetPhysicalDeviceQueueFamilyProperties(d, &qCount, nullptr);
            std::vector<VkQueueFamilyProperties> qProps(qCount);
            vkGetPhysicalDeviceQueueFamilyProperties(d, &qCount, qProps.data());
            bool hasCompute = false;
            for (const auto& qp : qProps) {
                if ((qp.queueFlags & VK_QUEUE_COMPUTE_BIT) != 0) {
                    hasCompute = true;
                    break;
                }
            }
            if (!hasCompute) continue;
            VkPhysicalDeviceProperties props {};
            vkGetPhysicalDeviceProperties(d, &props);
            int score = 10;
            if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU) score = 100;
            else if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) score = 200;
            else if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU) score = 5;
            if (score > bestScore) {
                bestScore = score;
                res.supported = true;
                res.deviceName = props.deviceName;
                res.apiVersion = props.apiVersion;
                res.maxStorageBufferRange = props.limits.maxStorageBufferRange;
            }
        }
    }
    vkDestroyInstance(inst, nullptr);
    return res;
}

bool runVulkanMfsrMerge(
    const std::vector<std::string>& framePaths,
    const MfsrParams& params,
    uint8_t* outBitmapPixels,
    uint32_t outBitmapStrideBytes,
    uint8_t* outMergedRawBytes,
    int32_t& outUsedFrames,
    std::string& outError,
    const std::function<void(float)>& onProgress
) {
    if (framePaths.empty() || params.rawWidth < 16 || params.rawHeight < 16 ||
        outBitmapPixels == nullptr || outMergedRawBytes == nullptr) {
        outError = "Invalid MFSR inputs";
        return false;
    }

    const uint32_t rawW = params.rawWidth;
    const uint32_t rawH = params.rawHeight;
    const uint32_t scale = (params.scale == 2u) ? 2u : 1u;
    const uint32_t outW = rawW * scale;
    const uint32_t outH = rawH * scale;
    const size_t rawByteCount = static_cast<size_t>(rawW) * rawH * 2ull;
    const uint32_t anchorIdx = std::min<uint32_t>(params.anchorIndex, static_cast<uint32_t>(framePaths.size() - 1));

    // Memory-map all available RAW frame files (instant, zero extra heap copies)
    std::vector<MappedRawFile> mappedFiles(framePaths.size());
    if (!mappedFiles[anchorIdx].openRead(framePaths[anchorIdx], rawByteCount)) {
        outError = "Anchor RAW frame missing or truncated";
        return false;
    }
    std::vector<uint32_t> candIndices;
    for (uint32_t i = 0; i < static_cast<uint32_t>(framePaths.size()); ++i) {
        if (i == anchorIdx) continue;
        if (mappedFiles[i].openRead(framePaths[i], rawByteCount)) {
            candIndices.push_back(i);
        }
    }

    VulkanComputeRunner vk;
    if (!vk.init(outError)) {
        return false;
    }

    onProgress(0.05f);

    // Pyramid sizes on quad-luma (W/2 x H/2)
    const uint32_t w0 = std::max(1u, rawW / 2u);
    const uint32_t h0 = std::max(1u, rawH / 2u);
    const uint32_t w1 = std::max(1u, w0 / 2u);
    const uint32_t h1 = std::max(1u, h0 / 2u);
    const uint32_t w2 = std::max(1u, w1 / 2u);
    const uint32_t h2 = std::max(1u, h1 / 2u);

    const uint32_t tX0 = divUp(w0, 16u), tY0 = divUp(h0, 16u);
    const uint32_t tX1 = divUp(w1, 16u), tY1 = divUp(h1, 16u);
    const uint32_t tX2 = divUp(w2, 16u), tY2 = divUp(h2, 16u);

    // Allocate persistent shared buffers for Pass 1 (Alignment + Bayer RAW16 merge)
    VkBuf anchorRawBuf, candRawBuf;
    VkBuf anchorPyr0, anchorPyr1, anchorPyr2;
    VkBuf candPyr0, candPyr1, candPyr2;
    VkBuf flowLvl2, flowLvl1;
    VkBuf bayerAccumBuf, outRawBuf;

    auto cleanupAll = [&]() {
        vk.destroyBuffer(anchorRawBuf);
        vk.destroyBuffer(candRawBuf);
        vk.destroyBuffer(anchorPyr0);
        vk.destroyBuffer(anchorPyr1);
        vk.destroyBuffer(anchorPyr2);
        vk.destroyBuffer(candPyr0);
        vk.destroyBuffer(candPyr1);
        vk.destroyBuffer(candPyr2);
        vk.destroyBuffer(flowLvl2);
        vk.destroyBuffer(flowLvl1);
        vk.destroyBuffer(bayerAccumBuf);
        vk.destroyBuffer(outRawBuf);
    };

    if (!vk.createBuffer(rawByteCount + 4ull, true, anchorRawBuf, outError) ||
        !vk.createBuffer(rawByteCount + 4ull, true, candRawBuf, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(w0) * h0 * 4ull, false, anchorPyr0, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(w1) * h1 * 4ull, false, anchorPyr1, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(w2) * h2 * 4ull, false, anchorPyr2, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(w0) * h0 * 4ull, false, candPyr0, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(w1) * h1 * 4ull, false, candPyr1, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(w2) * h2 * 4ull, false, candPyr2, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(tX2) * tY2 * 16ull, false, flowLvl2, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(tX1) * tY1 * 16ull, false, flowLvl1, outError) ||
        !vk.createBuffer(static_cast<VkDeviceSize>(rawW) * rawH * 8ull, false, bayerAccumBuf, outError) ||
        !vk.createBuffer(rawByteCount + 4ull, true, outRawBuf, outError)) {
        cleanupAll();
        return false;
    }

    std::vector<VkBuf> candFlows(candIndices.size());
    for (size_t c = 0; c < candIndices.size(); ++c) {
        // Host-visible so we can check alignment confidence quickly without extra staging
        if (!vk.createBuffer(static_cast<VkDeviceSize>(tX0) * tY0 * 16ull, true, candFlows[c], outError)) {
            for (auto& cf : candFlows) vk.destroyBuffer(cf);
            cleanupAll();
            return false;
        }
    }

    auto cleanupWithFlows = [&]() {
        for (auto& cf : candFlows) vk.destroyBuffer(cf);
        cleanupAll();
    };

    if (!vk.uploadBuffer(anchorRawBuf, mappedFiles[anchorIdx].ptr, rawByteCount)) {
        outError = "Failed to upload anchor RAW frame";
        cleanupWithFlows();
        return false;
    }

    std::vector<VkDescriptorSet> tempSets;
    if (!vk.beginCmd()) {
        outError = "beginCmd anchor failed";
        cleanupWithFlows();
        return false;
    }

    PushRawToLuma pR2L {
        rawW, rawH, w0, h0, params.cfaArrangement,
        static_cast<float>(std::max(255u, params.whiteLevel)), 0.f, 0.f,
        {params.blackLevel[0], params.blackLevel[1], params.blackLevel[2], params.blackLevel[3]},
        {params.wbGains[0], params.wbGains[1], params.wbGains[2], params.wbGains[3]}
    };
    if (!vk.cmdDispatch(vk.pipeRawToLuma_, {&anchorRawBuf, &anchorPyr0}, pR2L, divUp(w0, 16u), divUp(h0, 16u), tempSets)) {
        cleanupWithFlows();
        return false;
    }
    vk.cmdBarrier();

    PushPyramidDown pDown1 {w0, h0, w1, h1};
    if (!vk.cmdDispatch(vk.pipePyramidDown_, {&anchorPyr0, &anchorPyr1}, pDown1, divUp(w1, 16u), divUp(h1, 16u), tempSets)) {
        cleanupWithFlows();
        return false;
    }
    vk.cmdBarrier();

    PushPyramidDown pDown2 {w1, h1, w2, h2};
    if (!vk.cmdDispatch(vk.pipePyramidDown_, {&anchorPyr1, &anchorPyr2}, pDown2, divUp(w2, 16u), divUp(h2, 16u), tempSets)) {
        cleanupWithFlows();
        return false;
    }
    vk.cmdBarrier();

    PushBayerAccum pBayerAnchor {
        rawW, rawH, tX0, tY0, 1u,
        static_cast<float>(std::max(255u, params.whiteLevel)), 1.5f, 0.f,
        {params.blackLevel[0], params.blackLevel[1], params.blackLevel[2], params.blackLevel[3]}
    };
    if (!vk.cmdDispatch(vk.pipeBayerAccum_, {&anchorRawBuf, &anchorRawBuf, &candPyr0, &bayerAccumBuf}, pBayerAnchor, divUp(rawW, 16u), divUp(rawH, 16u), tempSets)) {
        cleanupWithFlows();
        return false;
    }

    if (!vk.submitAndWait(tempSets, outError)) {
        cleanupWithFlows();
        return false;
    }

    onProgress(0.14f);

    // Align each candidate via Hierarchical LK-R and accumulate into 1x Bayer buffer
    int32_t usedFrames = 1;
    std::vector<bool> candAccepted(candIndices.size(), false);
    const size_t totalCands = std::max<size_t>(1, candIndices.size());

    for (size_t c = 0; c < candIndices.size(); ++c) {
        const uint32_t fIdx = candIndices[c];
        if (!vk.uploadBuffer(candRawBuf, mappedFiles[fIdx].ptr, rawByteCount)) {
            continue;
        }
        if (!vk.beginCmd()) {
            outError = "beginCmd cand align failed";
            cleanupWithFlows();
            return false;
        }

        if (!vk.cmdDispatch(vk.pipeRawToLuma_, {&candRawBuf, &candPyr0}, pR2L, divUp(w0, 16u), divUp(h0, 16u), tempSets)) {
            cleanupWithFlows();
            return false;
        }
        vk.cmdBarrier();
        if (!vk.cmdDispatch(vk.pipePyramidDown_, {&candPyr0, &candPyr1}, pDown1, divUp(w1, 16u), divUp(h1, 16u), tempSets)) {
            cleanupWithFlows();
            return false;
        }
        vk.cmdBarrier();
        if (!vk.cmdDispatch(vk.pipePyramidDown_, {&candPyr1, &candPyr2}, pDown2, divUp(w2, 16u), divUp(h2, 16u), tempSets)) {
            cleanupWithFlows();
            return false;
        }
        vk.cmdBarrier();

        PushLkAlign lk2 {w2, h2, tX2, tY2, tX2, tY2, 0u, 4u};
        if (!vk.cmdDispatch(vk.pipeLkAlign_, {&anchorPyr2, &candPyr2, &flowLvl2, &flowLvl2}, lk2, divUp(tX2, 8u), divUp(tY2, 8u), tempSets)) {
            cleanupWithFlows();
            return false;
        }
        vk.cmdBarrier();

        PushLkAlign lk1 {w1, h1, tX1, tY1, tX2, tY2, 1u, 4u};
        if (!vk.cmdDispatch(vk.pipeLkAlign_, {&anchorPyr1, &candPyr1, &flowLvl2, &flowLvl1}, lk1, divUp(tX1, 8u), divUp(tY1, 8u), tempSets)) {
            cleanupWithFlows();
            return false;
        }
        vk.cmdBarrier();

        PushLkAlign lk0 {w0, h0, tX0, tY0, tX1, tY1, 1u, 5u};
        if (!vk.cmdDispatch(vk.pipeLkAlign_, {&anchorPyr0, &candPyr0, &flowLvl1, &candFlows[c]}, lk0, divUp(tX0, 8u), divUp(tY0, 8u), tempSets)) {
            cleanupWithFlows();
            return false;
        }
        vk.cmdBarrier();

        PushBayerAccum pBayerCand {
            rawW, rawH, tX0, tY0, 0u,
            static_cast<float>(std::max(255u, params.whiteLevel)), 1.0f, 0.f,
            {params.blackLevel[0], params.blackLevel[1], params.blackLevel[2], params.blackLevel[3]}
        };
        if (!vk.cmdDispatch(vk.pipeBayerAccum_, {&anchorRawBuf, &candRawBuf, &candFlows[c], &bayerAccumBuf}, pBayerCand, divUp(rawW, 16u), divUp(rawH, 16u), tempSets)) {
            cleanupWithFlows();
            return false;
        }

        if (!vk.submitAndWait(tempSets, outError)) {
            cleanupWithFlows();
            return false;
        }

        // Check tile alignment confidence so severely shaken frames are logged/skipped in MFSR pass
        const float* flowPtr = nullptr;
        if (vk.mapBufferRead(candFlows[c], reinterpret_cast<const void**>(&flowPtr))) {
            const uint32_t nTiles = tX0 * tY0;
            uint32_t goodTiles = 0;
            for (uint32_t t = 0; t < nTiles; ++t) {
                if (flowPtr[t * 4u + 2u] >= 0.20f) goodTiles++;
            }
            vk.unmapBuffer(candFlows[c]);
            if (goodTiles * 10u >= nTiles) {
                candAccepted[c] = true;
                usedFrames++;
            }
        } else {
            candAccepted[c] = true;
            usedFrames++;
        }

        onProgress(0.14f + 0.30f * (static_cast<float>(c + 1) / static_cast<float>(totalCands)));
    }

    // Resolve 1x merged Bayer RAW16 and free alignment pyramid/bayer buffers before Pass 2 strips
    const uint32_t pairW = divUp(rawW, 2u);
    if (!vk.beginCmd()) {
        outError = "beginCmd bayer resolve failed";
        cleanupWithFlows();
        return false;
    }
    PushBayerResolve pBayerRes {rawW, rawH, pairW, 0u};
    if (!vk.cmdDispatch(vk.pipeBayerResolve_, {&bayerAccumBuf, &outRawBuf}, pBayerRes, divUp(pairW, 16u), divUp(rawH, 16u), tempSets) ||
        !vk.submitAndWait(tempSets, outError)) {
        cleanupWithFlows();
        return false;
    }
    if (!vk.downloadBuffer(outRawBuf, outMergedRawBytes, rawByteCount)) {
        outError = "Failed to download merged RAW16";
        cleanupWithFlows();
        return false;
    }

    // Free large Pass 1 buffers so Pass 2 strips have maximum VRAM headroom
    vk.destroyBuffer(bayerAccumBuf);
    vk.destroyBuffer(outRawBuf);
    vk.destroyBuffer(anchorPyr1);
    vk.destroyBuffer(anchorPyr2);
    vk.destroyBuffer(candPyr1);
    vk.destroyBuffer(candPyr2);
    vk.destroyBuffer(flowLvl2);
    vk.destroyBuffer(flowLvl1);

    onProgress(0.48f);

    // Pass 2: Strip-based LK-R MFSR RGB reconstruction (1x or 2x)
    // Target <= ~150 MB strip working memory across accumColor (16B) + accumWeights (8B) + outRgba (4B) = 28B/pixel
    const uint64_t maxStripPixels = 5'200'000ull;
    uint32_t stripOutH = static_cast<uint32_t>(std::max<uint64_t>(128ull, maxStripPixels / std::max(1u, outW)));
    stripOutH = std::min(outH, (stripOutH / 16u) * 16u);
    if (stripOutH == 0u) stripOutH = outH;

    VkBuf accumColorBuf, accumWeightsBuf, outRgbaBuf;
    const VkDeviceSize stripElems = static_cast<VkDeviceSize>(outW) * stripOutH;
    if (!vk.createBuffer(stripElems * 16ull, false, accumColorBuf, outError) ||
        !vk.createBuffer(stripElems * 8ull, false, accumWeightsBuf, outError) ||
        !vk.createBuffer(stripElems * 4ull, true, outRgbaBuf, outError)) {
        vk.destroyBuffer(accumColorBuf);
        vk.destroyBuffer(accumWeightsBuf);
        vk.destroyBuffer(outRgbaBuf);
        cleanupWithFlows();
        return false;
    }

    const float sigmaSpatial = (scale == 2u) ? 0.50f : 0.62f;
    const float sigmaLuma = 0.048f;
    const uint32_t numStrips = divUp(outH, stripOutH);
    uint32_t stripIdx = 0;

    for (uint32_t y0 = 0; y0 < outH; y0 += stripOutH) {
        const uint32_t curStripH = std::min(stripOutH, outH - y0);

        if (!vk.beginCmd()) {
            outError = "beginCmd mfsr anchor strip failed";
            vk.destroyBuffer(accumColorBuf);
            vk.destroyBuffer(accumWeightsBuf);
            vk.destroyBuffer(outRgbaBuf);
            cleanupWithFlows();
            return false;
        }

        PushMfsrAccum pMfsrAnchor {
            rawW, rawH, outW, outH, y0, curStripH, params.cfaArrangement, scale,
            tX0, tY0, 1u, static_cast<float>(std::max(255u, params.whiteLevel)),
            1.65f, sigmaLuma, sigmaSpatial, 0.f,
            {params.blackLevel[0], params.blackLevel[1], params.blackLevel[2], params.blackLevel[3]}
        };
        if (!vk.cmdDispatch(
                vk.pipeMfsrAccum_,
                {&anchorRawBuf, &anchorPyr0, &anchorPyr0, &anchorPyr0, &accumColorBuf, &accumWeightsBuf},
                pMfsrAnchor,
                divUp(outW, 16u), divUp(curStripH, 16u),
                tempSets
            ) || !vk.submitAndWait(tempSets, outError)) {
            vk.destroyBuffer(accumColorBuf);
            vk.destroyBuffer(accumWeightsBuf);
            vk.destroyBuffer(outRgbaBuf);
            cleanupWithFlows();
            return false;
        }

        for (size_t c = 0; c < candIndices.size(); ++c) {
            if (!candAccepted[c]) continue;
            const uint32_t fIdx = candIndices[c];
            if (!vk.uploadBuffer(candRawBuf, mappedFiles[fIdx].ptr, rawByteCount)) continue;

            if (!vk.beginCmd()) {
                outError = "beginCmd mfsr cand strip failed";
                vk.destroyBuffer(accumColorBuf);
                vk.destroyBuffer(accumWeightsBuf);
                vk.destroyBuffer(outRgbaBuf);
                cleanupWithFlows();
                return false;
            }
            if (!vk.cmdDispatch(vk.pipeRawToLuma_, {&candRawBuf, &candPyr0}, pR2L, divUp(w0, 16u), divUp(h0, 16u), tempSets)) {
                vk.destroyBuffer(accumColorBuf);
                vk.destroyBuffer(accumWeightsBuf);
                vk.destroyBuffer(outRgbaBuf);
                cleanupWithFlows();
                return false;
            }
            vk.cmdBarrier();

            PushMfsrAccum pMfsrCand {
                rawW, rawH, outW, outH, y0, curStripH, params.cfaArrangement, scale,
                tX0, tY0, 0u, static_cast<float>(std::max(255u, params.whiteLevel)),
                1.0f, sigmaLuma, sigmaSpatial, 0.f,
                {params.blackLevel[0], params.blackLevel[1], params.blackLevel[2], params.blackLevel[3]}
            };
            if (!vk.cmdDispatch(
                    vk.pipeMfsrAccum_,
                    {&candRawBuf, &anchorPyr0, &candPyr0, &candFlows[c], &accumColorBuf, &accumWeightsBuf},
                    pMfsrCand,
                    divUp(outW, 16u), divUp(curStripH, 16u),
                    tempSets
                ) || !vk.submitAndWait(tempSets, outError)) {
                vk.destroyBuffer(accumColorBuf);
                vk.destroyBuffer(accumWeightsBuf);
                vk.destroyBuffer(outRgbaBuf);
                cleanupWithFlows();
                return false;
            }
        }

        if (!vk.beginCmd()) {
            outError = "beginCmd mfsr resolve failed";
            vk.destroyBuffer(accumColorBuf);
            vk.destroyBuffer(accumWeightsBuf);
            vk.destroyBuffer(outRgbaBuf);
            cleanupWithFlows();
            return false;
        }
        PushMfsrResolve pResolve {
            outW, curStripH, 0u, 0u,
            {params.wbGains[0], params.wbGains[1], params.wbGains[2], params.wbGains[3]},
            {params.ccm[0], params.ccm[1], params.ccm[2], 0.f},
            {params.ccm[3], params.ccm[4], params.ccm[5], 0.f},
            {params.ccm[6], params.ccm[7], params.ccm[8], 0.f}
        };
        if (!vk.cmdDispatch(
                vk.pipeMfsrResolve_,
                {&accumColorBuf, &accumWeightsBuf, &outRgbaBuf},
                pResolve,
                divUp(outW, 16u), divUp(curStripH, 16u),
                tempSets
            ) || !vk.submitAndWait(tempSets, outError)) {
            vk.destroyBuffer(accumColorBuf);
            vk.destroyBuffer(accumWeightsBuf);
            vk.destroyBuffer(outRgbaBuf);
            cleanupWithFlows();
            return false;
        }

        const uint32_t* stripPtr = nullptr;
        if (!vk.mapBufferRead(outRgbaBuf, reinterpret_cast<const void**>(&stripPtr))) {
            outError = "Failed to map MFSR output strip";
            vk.destroyBuffer(accumColorBuf);
            vk.destroyBuffer(accumWeightsBuf);
            vk.destroyBuffer(outRgbaBuf);
            cleanupWithFlows();
            return false;
        }

        copyStripUprightCropped(
            stripPtr,
            outW,
            outH,
            y0,
            curStripH,
            params.jpegOrientation,
            params.isFront,
            params.cropLeft,
            params.cropTop,
            params.cropWidth,
            params.cropHeight,
            outBitmapPixels,
            outBitmapStrideBytes
        );
        vk.unmapBuffer(outRgbaBuf);

        stripIdx++;
        onProgress(0.48f + 0.47f * (static_cast<float>(stripIdx) / static_cast<float>(std::max(1u, numStrips))));
    }

    vk.destroyBuffer(accumColorBuf);
    vk.destroyBuffer(accumWeightsBuf);
    vk.destroyBuffer(outRgbaBuf);
    cleanupWithFlows();

    outUsedFrames = usedFrames;
    return true;
}

} // namespace monolens
