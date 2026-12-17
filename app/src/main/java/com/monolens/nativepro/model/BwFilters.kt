package com.monolens.nativepro.model

object BwFilters {
    data class ColorFilterDef(
        val id: BwColorFilterId,
        val labelPt: String,
        val shortPt: String,
        val labelEn: String,
        val shortEn: String,
        val descPt: String,
        val descEn: String,
        val swatchColor: Long,
        val r: Float,
        val g: Float,
        val b: Float
    )

    val ALL: List<ColorFilterDef> = listOf(
        ColorFilterDef(
            id = BwColorFilterId.NEUTRAL,
            labelPt = "Neutro",
            shortPt = "Neutro",
            labelEn = "Neutral",
            shortEn = "Neutral",
            descPt = "Luminância padrão Rec.709 equilibrada",
            descEn = "Balanced Rec.709 standard luminance",
            swatchColor = 0xFFD4D4D8L,
            r = 0.2126f, g = 0.7152f, b = 0.0722f
        ),
        ColorFilterDef(
            id = BwColorFilterId.YELLOW,
            labelPt = "Amarelo #8",
            shortPt = "Amarelo",
            labelEn = "Yellow #8",
            shortEn = "Yellow",
            descPt = "Contraste natural, realça nuvens subtis",
            descEn = "Natural contrast, brings out subtle clouds",
            swatchColor = 0xFFFACC15L,
            r = 0.34f, g = 0.58f, b = 0.08f
        ),
        ColorFilterDef(
            id = BwColorFilterId.ORANGE,
            labelPt = "Laranja #21",
            shortPt = "Laranja",
            labelEn = "Orange #21",
            shortEn = "Orange",
            descPt = "Clássico de rua: escurece céus e limpa pele",
            descEn = "Street classic: darkens skies and smooths skin",
            swatchColor = 0xFFFB923CL,
            r = 0.48f, g = 0.44f, b = 0.08f
        ),
        ColorFilterDef(
            id = BwColorFilterId.RED,
            labelPt = "Vermelho #25",
            shortPt = "Vermelho",
            labelEn = "Red #25",
            shortEn = "Red",
            descPt = "Céus dramáticos e contraste arquitetónico",
            descEn = "Dramatic skies and architectural contrast",
            swatchColor = 0xFFEF4444L,
            r = 0.68f, g = 0.27f, b = 0.05f
        ),
        ColorFilterDef(
            id = BwColorFilterId.GREEN,
            labelPt = "Verde #11",
            shortPt = "Verde",
            labelEn = "Green #11",
            shortEn = "Green",
            descPt = "Separação rica em folhagem e retratos",
            descEn = "Rich separation in foliage and portraits",
            swatchColor = 0xFF4ADE80L,
            r = 0.15f, g = 0.70f, b = 0.15f
        ),
        ColorFilterDef(
            id = BwColorFilterId.BLUE,
            labelPt = "Azul #47",
            shortPt = "Azul",
            labelEn = "Blue #47",
            shortEn = "Blue",
            descPt = "Atmosfera brumosa e microtextura marcada",
            descEn = "Misty atmosphere and pronounced microtexture",
            swatchColor = 0xFF60A5FAL,
            r = 0.08f, g = 0.28f, b = 0.64f
        ),
        ColorFilterDef(
            id = BwColorFilterId.HOYA_R72,
            labelPt = "Hoya R72 (IR)",
            shortPt = "Hoya R72",
            labelEn = "Hoya R72 (IR)",
            shortEn = "Hoya R72",
            descPt = "Infravermelho 720nm: folhagem branca (Wood) e céus negros",
            descEn = "720nm Infrared look: luminous foliage (Wood effect) and jet-black skies",
            swatchColor = 0xFF581C1CL,
            r = 0.72f, g = 0.34f, b = -0.06f
        ),
        ColorFilterDef(
            id = BwColorFilterId.HIGH_KEY,
            labelPt = "High-Key Art",
            shortPt = "High-Key",
            labelEn = "High-Key Art",
            shortEn = "High-Key",
            descPt = "Estilo Fine-Art: brancos luminosos e etéreos com pretos profundos",
            descEn = "Fine-Art style: luminous ethereal whites with deep blacks",
            swatchColor = 0xFFF8FAFCL,
            r = 0.35f, g = 0.52f, b = 0.13f
        ),
        ColorFilterDef(
            id = BwColorFilterId.MATTE_NOIR,
            labelPt = "Matte Noir",
            shortPt = "Matte Noir",
            labelEn = "Matte Noir",
            shortEn = "Matte Noir",
            descPt = "Filme fosco de rua: pretos carvão levantados e halation subtil",
            descEn = "Street matte film: lifted charcoal blacks and subtle halation glow",
            swatchColor = 0xFF334155L,
            r = 0.25f, g = 0.65f, b = 0.10f
        )
    )

    fun getWeights(id: BwColorFilterId): Triple<Float, Float, Float> {
        val f = ALL.firstOrNull { it.id == id } ?: ALL.first()
        return Triple(f.r, f.g, f.b)
    }

    fun getShaderMode(id: BwColorFilterId): Int =
        when (id) {
            BwColorFilterId.HOYA_R72 -> 1
            BwColorFilterId.HIGH_KEY -> 2
            BwColorFilterId.MATTE_NOIR -> 3
            else -> 0
        }

    fun getDef(id: BwColorFilterId): ColorFilterDef =
        ALL.firstOrNull { it.id == id } ?: ALL.first()

    val BUILT_IN_RECIPES: List<FilmRecipe> = listOf(
        FilmRecipe(
            id = "builtin-neutral",
            name = "Padrão P&B",
            isBuiltIn = true,
            settings = FilterSettings()
        ),
        FilmRecipe(
            id = "builtin-trix",
            name = "Tri-X 400",
            isBuiltIn = true,
            settings = FilterSettings(
                colorFilter = BwColorFilterId.ORANGE,
                contrast = 1.12f,
                grain = 0.34f,
                vignette = 0.22f,
                curvePoints = listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.25f, 0.17f),
                    CurvePoint(0.75f, 0.85f),
                    CurvePoint(1f, 1f)
                )
            )
        ),
        FilmRecipe(
            id = "builtin-hp5",
            name = "Ilford HP5",
            isBuiltIn = true,
            settings = FilterSettings(
                colorFilter = BwColorFilterId.YELLOW,
                midTone = 1.05f,
                grain = 0.28f,
                vignette = 0.14f,
                curvePoints = listOf(
                    CurvePoint(0f, 0.04f),
                    CurvePoint(0.26f, 0.29f),
                    CurvePoint(0.74f, 0.78f),
                    CurvePoint(1f, 1f)
                )
            )
        ),
        FilmRecipe(
            id = "builtin-delta",
            name = "Delta 100",
            isBuiltIn = true,
            settings = FilterSettings(
                colorFilter = BwColorFilterId.YELLOW,
                contrast = 1.08f,
                grain = 0.08f,
                vignette = 0.10f,
                curvePoints = listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.24f, 0.20f),
                    CurvePoint(0.76f, 0.82f),
                    CurvePoint(1f, 1f)
                )
            )
        ),
        FilmRecipe(
            id = "builtin-noir",
            name = "Noir Rua",
            isBuiltIn = true,
            settings = FilterSettings(
                colorFilter = BwColorFilterId.RED,
                contrast = 1.18f,
                grain = 0.24f,
                vignette = 0.42f,
                curvePoints = listOf(
                    CurvePoint(0f, 0f),
                    CurvePoint(0.28f, 0.10f),
                    CurvePoint(0.72f, 0.90f),
                    CurvePoint(1f, 1f)
                )
            )
        ),
        FilmRecipe(
            id = "builtin-highkey",
            name = "High-Key Art",
            isBuiltIn = true,
            settings = FilterSettings(
                colorFilter = BwColorFilterId.HIGH_KEY,
                midTone = 1.22f,
                contrast = 1.12f,
                grain = 0.05f,
                vignette = 0.0f
            )
        ),
        FilmRecipe(
            id = "builtin-mattenoir",
            name = "Matte Noir",
            isBuiltIn = true,
            settings = FilterSettings(
                colorFilter = BwColorFilterId.MATTE_NOIR,
                midTone = 1.15f,
                contrast = 1.18f,
                grain = 0.22f,
                vignette = 0.25f
            )
        )
    )
}
