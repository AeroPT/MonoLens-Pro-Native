$bt = "C:\Android\build-tools\36.0.0"
$apk = "D:\Developer\MonoLensProNative\app\build\outputs\apk\debug\app-debug-16k.apk"
$ks = "C:\Users\paulo\.android\debug.keystore"

& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android $apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& "$bt\apksigner.bat" verify --verbose $apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

adb -s 2B081FDH20016L install -r $apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

adb -s 2B081FDH20016L shell monkey -p com.monolens.nativepro -c android.intent.category.LAUNCHER 1