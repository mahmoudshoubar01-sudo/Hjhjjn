package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// KODO Official Monochrome Light Palette
val KodoBgLight = Color(0xFFFFFFFF)
val KodoSecondaryBgLight = Color(0xFFF2F2F2)
val KodoCardLight = Color(0xFFFFFFFF)
val KodoSurfaceHighLight = Color(0xFFEBEBEB)
val KodoBorderLight = Color(0xFFE5E5E5)
val KodoOutlineLight = Color(0xFFC8C8C8)
val KodoPrimaryLight = Color(0xFF000000)
val KodoTextPrimaryLight = Color(0xFF000000)
val KodoTextSecondaryLight = Color(0xFF666666)

// KODO Official Monochrome Dark Palette
val KodoBgDark = Color(0xFF080808)
val KodoSecondaryBgDark = Color(0xFF151515)
val KodoCardDark = Color(0xFF191919)
val KodoSurfaceHighDark = Color(0xFF222222)
val KodoBorderDark = Color(0xFF303030)
val KodoOutlineDark = Color(0xFF474747)
val KodoPrimaryDark = Color(0xFFFFFFFF)
val KodoTextPrimaryDark = Color(0xFFFFFFFF)
val KodoTextSecondaryDark = Color(0xFFB0B0B0)

// Monochrome semantic aliases (kept crisp & neutral across KODO surfaces)
val ForgeBgDark = KodoBgDark
val ForgeSurfaceDark = KodoCardDark
val ForgeSurfaceHighDark = KodoSecondaryBgDark
val ForgeSurfaceHighestDark = KodoSurfaceHighDark
val ForgeOutlineDark = KodoOutlineDark
val ForgeOutlineVariantDark = KodoBorderDark
val ForgeCyan = Color(0xFFD4D4D4)
val ForgeCyanDeep = Color(0xFFA3A3A3)
val ForgeCyanContainer = Color(0xFF242424)
val ForgeAmber = Color(0xFF9E9E9E)
val ForgeAmberContainer = Color(0xFF222222)
val ForgeEmerald = Color(0xFFE5E5E5)
val ForgeEmeraldContainer = Color(0xFF262626)
val ForgeCrimson = Color(0xFFB8B8B8)
val ForgeCrimsonContainer = Color(0xFF2A2A2A)
val ForgeViolet = Color(0xFFC8C8C8)
val ForgeTextPrimaryDark = KodoTextPrimaryDark
val ForgeTextSecondaryDark = KodoTextSecondaryDark

val ForgeBgLight = KodoBgLight
val ForgeSurfaceLight = KodoCardLight
val ForgeSurfaceHighLight = KodoSecondaryBgLight
val ForgeSurfaceHighestLight = KodoSurfaceHighLight
val ForgeOutlineLight = KodoOutlineLight
val ForgeOutlineVariantLight = KodoBorderLight
val ForgeCyanLight = Color(0xFF1A1A1A)
val ForgeCyanContainerLight = Color(0xFFEBEBEB)
val ForgeAmberLight = Color(0xFF4D4D4D)
val ForgeAmberContainerLight = Color(0xFFEDEDED)
val ForgeEmeraldLight = Color(0xFF111111)
val ForgeCrimsonLight = Color(0xFF333333)

// Syntax Highlighting Palettes
data class SyntaxPalette(
    val id: String,
    val displayName: String,
    val background: Color,
    val gutterBackground: Color,
    val gutterText: Color,
    val activeLine: Color,
    val plain: Color,
    val keyword: Color,
    val string: Color,
    val number: Color,
    val comment: Color,
    val annotation: Color,
    val type: Color,
    val function: Color,
    val tag: Color,
    val attribute: Color,
    val operator: Color,
)

val SyntaxKodoDark = SyntaxPalette(
    id = "kodo_dark",
    displayName = "KODO Mono Dark",
    background = Color(0xFF0A0A0A),
    gutterBackground = Color(0xFF111111),
    gutterText = Color(0xFF5A5A5A),
    activeLine = Color(0xFF181818),
    plain = Color(0xFFF2F2F2),
    keyword = Color(0xFFFFFFFF),
    string = Color(0xFFC8C8C8),
    number = Color(0xFFE0E0E0),
    comment = Color(0xFF6B6B6B),
    annotation = Color(0xFFB5B5B5),
    type = Color(0xFFE8E8E8),
    function = Color(0xFFDADADA),
    tag = Color(0xFFFFFFFF),
    attribute = Color(0xFFBFBFBF),
    operator = Color(0xFF9E9E9E),
)

val SyntaxKodoLight = SyntaxPalette(
    id = "kodo_light",
    displayName = "KODO Mono Light",
    background = Color(0xFFFFFFFF),
    gutterBackground = Color(0xFFF5F5F5),
    gutterText = Color(0xFF8C8C8C),
    activeLine = Color(0xFFF0F0F0),
    plain = Color(0xFF111111),
    keyword = Color(0xFF000000),
    string = Color(0xFF424242),
    number = Color(0xFF2B2B2B),
    comment = Color(0xFF858585),
    annotation = Color(0xFF525252),
    type = Color(0xFF1F1F1F),
    function = Color(0xFF2E2E2E),
    tag = Color(0xFF000000),
    attribute = Color(0xFF4F4F4F),
    operator = Color(0xFF666666),
)

val SyntaxObsidianForge = SyntaxPalette(
    id = "obsidian_forge",
    displayName = "KODO Carbon",
    background = Color(0xFF0C0C0C),
    gutterBackground = Color(0xFF121212),
    gutterText = Color(0xFF5E5E5E),
    activeLine = Color(0xFF191919),
    plain = Color(0xFFEBEBEB),
    keyword = Color(0xFFFFFFFF),
    string = Color(0xFFC2C2C2),
    number = Color(0xFFDCDCDC),
    comment = Color(0xFF6E6E6E),
    annotation = Color(0xFFB0B0B0),
    type = Color(0xFFE4E4E4),
    function = Color(0xFFD4D4D4),
    tag = Color(0xFFFFFFFF),
    attribute = Color(0xFFB8B8B8),
    operator = Color(0xFF999999),
)

val SyntaxMidnightCyan = SyntaxPalette(
    id = "midnight_cyan",
    displayName = "Graphite Contrast",
    background = Color(0xFF111111),
    gutterBackground = Color(0xFF161616),
    gutterText = Color(0xFF666666),
    activeLine = Color(0xFF1D1D1D),
    plain = Color(0xFFF5F5F5),
    keyword = Color(0xFFFFFFFF),
    string = Color(0xFFCFCFCF),
    number = Color(0xFFE2E2E2),
    comment = Color(0xFF707070),
    annotation = Color(0xFFB8B8B8),
    type = Color(0xFFEDEDED),
    function = Color(0xFFD8D8D8),
    tag = Color(0xFFFFFFFF),
    attribute = Color(0xFFC0C0C0),
    operator = Color(0xFFA0A0A0),
)

val SyntaxSolarizedDark = SyntaxPalette(
    id = "solarized_dark",
    displayName = "Soft Ink (Color)",
    background = Color(0xFF0F1115),
    gutterBackground = Color(0xFF14171D),
    gutterText = Color(0xFF5C6370),
    activeLine = Color(0xFF1A1E26),
    plain = Color(0xFFE6EDF3),
    keyword = Color(0xFF93C5FD),
    string = Color(0xFF86EFAC),
    number = Color(0xFFFCD34D),
    comment = Color(0xFF6B7280),
    annotation = Color(0xFFFDBA74),
    type = Color(0xFFD8B4FE),
    function = Color(0xFF67E8F9),
    tag = Color(0xFFFCA5A5),
    attribute = Color(0xFFFDE68A),
    operator = Color(0xFFCBD5E1),
)

val SyntaxDaylight = SyntaxKodoLight.copy(id = "daylight", displayName = "Paper Light")

val AllSyntaxPalettes = listOf(
    SyntaxKodoDark,
    SyntaxKodoLight,
    SyntaxObsidianForge,
    SyntaxMidnightCyan,
    SyntaxSolarizedDark,
    SyntaxDaylight,
)

fun syntaxPaletteById(id: String): SyntaxPalette =
    AllSyntaxPalettes.firstOrNull { it.id == id } ?: SyntaxKodoDark
