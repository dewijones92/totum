package com.dewijones92.totum.theme

import androidx.compose.ui.graphics.Color

/**
 * Totum's palette. Bright and playful by choice (Dewi, 2026-07-25), so it is a *defined*
 * brand rather than whatever the wallpaper happens to be — which is why [TotumTheme] has
 * dynamic colour off by default.
 *
 * A warm hero with a cool counterpart, which is also the app's own shape: one whole made
 * of two halves. Tangerine carries actions, cyan carries the second pillar, and lemon is
 * the highlight that stops it reading as corporate orange.
 */

// Hero — tangerine. Warm and energetic, and distinct from YouTube red / Spotify green.
val Tangerine90 = Color(0xFFFFDBC8)
val Tangerine80 = Color(0xFFFFB68C)
val Tangerine60 = Color(0xFFFF8A3D)
val Tangerine40 = Color(0xFFE85D04)
val Tangerine20 = Color(0xFF7A2E00)
val Tangerine10 = Color(0xFF421700)

// Counterpart — cyan.
val Cyan90 = Color(0xFFC6F1FF)
val Cyan80 = Color(0xFF7FDFFF)
val Cyan40 = Color(0xFF0089B0)
val Cyan20 = Color(0xFF00465C)

// Highlight — lemon.
val Lemon90 = Color(0xFFFFF2C2)
val Lemon80 = Color(0xFFFFD84D)
val Lemon40 = Color(0xFF8A6100)
val Lemon20 = Color(0xFF4A3200)

// Neutrals kept warm, so surfaces sit with the hero rather than fighting it.
val Sand100 = Color(0xFFFFFFFF)
val Sand99 = Color(0xFFFFFBF7)
val Sand97 = Color(0xFFFFF6EE)
val Sand95 = Color(0xFFFFF1E6)
val Sand90 = Color(0xFFF2E4D8)
val Sand85 = Color(0xFFEADBCD)
val Sand50 = Color(0xFF8C7B6E)
val Sand30 = Color(0xFF52453B)
val Sand20 = Color(0xFF382E26)
val Sand15 = Color(0xFF2A221C)
val Sand25 = Color(0xFF43382F)
val Sand10 = Color(0xFF1E1813)
val Sand12 = Color(0xFF231C17)
val Sand5 = Color(0xFF17120E)

// Laurel — gold, for the side quests only: laurels, ranks and their accents.
val Laurel90 = Color(0xFFFFE9A8)
val Laurel80 = Color(0xFFF0C64B)
val Laurel40 = Color(0xFF8C6A00)
val Laurel30 = Color(0xFF6A4F00)
val Laurel20 = Color(0xFF3F2E00)

val ClockDial = Sand20
val ClockDialDots = Sand90
val ClockPlenty = Color(0xFF22A7D0)
val ClockUnderHalf = Lemon80
val ClockNearlyOver = Tangerine40
val ClockSun = Lemon80

val PartOrange = Tangerine40
val PartBlue = Cyan40
val PartGold = Laurel40
val PartGreen = Color(0xFF2E7D4F)
val PartPurple = Color(0xFF6A4FA3)
val PartRed = Color(0xFFB3363E)
val PartSand = Sand30

val Red80 = Color(0xFFFFB4AB)
val Red40 = Color(0xFFBA1A1A)
val Red20 = Color(0xFF690005)

// The kids' corner — painted landscapes: a meadow, a valley of dinosaurs, a seaside, and all three at night.
val KidsMeadowSky = listOf(Color(0xFF58C4F6), Color(0xFFA9E4FB), Color(0xFFFFF3D6))
val KidsMeadowFar = listOf(Color(0xFF9ED9C9), Color(0xFF7CC7B4))
val KidsMeadowMid = listOf(Color(0xFF8FD46A), Color(0xFF62B94C))
val KidsMeadowNear = listOf(Color(0xFF6CC644), Color(0xFF3E9E35))
val KidsMeadowLeaf = listOf(Color(0xFF9BE070), Color(0xFF3F9E3A))
val KidsMeadowPetals = listOf(Color(0xFFFF8FB1), Color(0xFFFFFFFF), Color(0xFFFFB347), Color(0xFFC79BFF))
val KidsMeadowTrack = Color(0xFF8C6A4F)

val KidsValleySky = listOf(Color(0xFFFF9E6B), Color(0xFFFFC98A), Color(0xFFFFE9BF))
val KidsValleyFar = listOf(Color(0xFFC98BA8), Color(0xFFB57595))
val KidsValleyMid = listOf(Color(0xFF7FC08A), Color(0xFF4F9F77))
val KidsValleyNear = listOf(Color(0xFF4FB286), Color(0xFF26806A))
val KidsValleyLeaf = listOf(Color(0xFF7FD39A), Color(0xFF2A7F63))
val KidsValleyTrack = Color(0xFF7A4B3A)

val KidsSeasideSky = listOf(Color(0xFF4FB9F0), Color(0xFFB4E8FA), Color(0xFFFFF6E0))
val KidsSeasideSea = listOf(Color(0xFF3FB4D8), Color(0xFF1E86B8))
val KidsSeasideSand = listOf(Color(0xFFFFE6A8), Color(0xFFF2C879))
val KidsSeasideNear = listOf(Color(0xFF8AD06A), Color(0xFF4AA84A))
val KidsSeasideLeaf = listOf(Color(0xFFA6E07A), Color(0xFF4AA04A))

val KidsNightSky = listOf(Color(0xFF1B1F5E), Color(0xFF3B3F94), Color(0xFF7A66B8))
val KidsNightFar = listOf(Color(0xFF3C4A8C), Color(0xFF333F7C))
val KidsNightMid = listOf(Color(0xFF2F6B78), Color(0xFF235461))
val KidsNightNear = listOf(Color(0xFF1F5A56), Color(0xFF123F42))
val KidsNightLeaf = listOf(Color(0xFF3F8F86), Color(0xFF1B4B55))
val KidsNightPetals = listOf(Color(0xFF8E86D6), Color(0xFF6FA8D6), Color(0xFFD6A8E8))
val KidsNightTrack = Color(0xFF3A2E4F)

val KidsRainSky = listOf(Color(0xFF7DB2D2), Color(0xFFB3D5E6), Color(0xFFE4F1F4))
val KidsRainCloud = Color(0xFFC3D2DE)
val KidsDrop = Color(0xFF5FA9DB)
val KidsRainbow = listOf(
    Color(0xFFFF7B7B),
    Color(0xFFFFB25C),
    Color(0xFFFFE573),
    Color(0xFF7BDD8B),
    Color(0xFF63B3F5),
    Color(0xFFB9A0FA),
)

val KidsSnow = Color(0xFFF8FBFF)
val KidsSnowShade = Color(0xFFC6DDF0)
val KidsNightSnow = Color(0xFFA3B4E2)
val KidsSnowSky = listOf(Color(0xFF8CC3E8), Color(0xFFC9E3F4), Color(0xFFF4F8FC))
val KidsSnowSmoke = Color(0xFF7F95B0)
val KidsCarrot = Color(0xFFFF8C42)

val KidsEveningSky = listOf(Color(0xFF7463B8), Color(0xFFF29A92), Color(0xFFFFD7A1))
val KidsEveningSun = Color(0xFFFFA04F)
val KidsEveningCloud = Color(0xFFFFD0C2)
val KidsDusk = Color(0xFF6B4C86)

val KidsBridge = listOf(Color(0xFFF0626B), Color(0xFFC23A48))
val KidsStone = listOf(Color(0xFFE3D9CD), Color(0xFFA99B8D))
val KidsTunnel = Color(0xFF2A2338)

val KidsSun = Color(0xFFFFD84D)
val KidsMoon = Color(0xFFFFF6D8)
val KidsLight = Color(0xFFFFFDF2)

val KidsMapGrass = Color(0xFF8BD06A)
val KidsMapSea = Color(0xFF6CC7EE)
val KidsMapSand = Color(0xFFFBE6B0)
val KidsMapIsland = Color(0xFFA4DC7F)
val KidsMountain = listOf(Color(0xFF55B06C), Color(0xFF469D5D))
val KidsMountainFar = listOf(Color(0xFF5FB98A), Color(0xFF4FA87A))
val KidsMountainNight = listOf(Color(0xFF3D5A94), Color(0xFF36508A))
val KidsPartySky = listOf(Color(0xFF322C78), Color(0xFF4E3FA0))
val KidsPartyGrass = Color(0xFF1E5B52)
val KidsLanterns = listOf(Color(0xFFF2583E), Color(0xFFFF9A2B), Color(0xFFFFD84D))
val KidsCloth = Color(0xFFFF9DBC)
val KidsJumpers = listOf(Color(0xFFC86B9B), Color(0xFF4B8FE2), Color(0xFFF4EFE6), Color(0xFF7A5FD6))
val KidsKitchen = listOf(Color(0xFFFFE3EA), Color(0xFFFFD3DF))
val KidsCounter = listOf(Color(0xFFEAB27C), Color(0xFFD99A62))
val KidsBatter = listOf(Color(0xFFFFE9A8), Color(0xFFF7A53D))
val KidsSpoon = Color(0xFFB9773F)
val KidsSponge = listOf(Color(0xFFFFD98A), Color(0xFFFFB45C))
val KidsCream = listOf(Color(0xFF8FD3FF), Color(0xFFFFB3CB))
val KidsPlate = Color(0xFFDFE9F5)

val KidsHoney = listOf(Color(0xFFFFCB66), Color(0xFFF3A63A), Color(0xFFD47D22))
val KidsMuzzle = listOf(Color(0xFFFFF8E6), Color(0xFFFBD9A0))
val KidsFur = listOf(Color(0xFFB06527), Color(0xFF7D4216), Color(0xFFC98038))
val KidsBrow = Color(0xFFB87324)
val KidsLook = Color(0xFF33243F)
val KidsBlush = Color(0xFFFF8F6B)
val KidsMouth = listOf(Color(0xFF7C2440), Color(0xFFFF8B8B))
val KidsScarf = listOf(Color(0xFF46B566), Color(0xFF6FD07F), Color(0xFF2F9A52))
val KidsPebble = listOf(Color(0xFF8FA6C4), Color(0xFFE6EEFB), Color(0xFF5F789C))
val KidsCap = listOf(Color(0xFF3F7FD6), Color(0xFF2B5FA8))
val KidsGold = Color(0xFFFFD23F)
val KidsRight = Color(0xFF2EB86A)
val KidsRightBorder = Color(0xFF1F8E4E)
val KidsTryAgain = Color(0xFFE86A42)
val KidsTryAgainBorder = Color(0xFFC44D28)
val KidsStarDim = Color(0xFFC8C2D6)
val KidsStraw = listOf(Color(0xFFF6DC8C), Color(0xFFCF9D4A))
val KidsToy = Color(0xFFE8503A)
val KidsGlass = Color(0xFF5CC8F5)

val KidsFlame = Color(0xFFFF9A2B)
val KidsPaints = listOf(
    Color(0xFFF2583E),
    Color(0xFFFFD84D),
    Color(0xFF4FB54A),
    Color(0xFF3F7FE0),
    Color(0xFFFFFDF2),
)
val KidsCloud = Color(0xFFFFFFFF)
val KidsNightCloud = Color(0xFF6A6BB5)
val KidsTrunk = Color(0xFF8A5A3C)
val KidsStalk = Color(0xFF2F8A3A)
val KidsInk = Color(0xFF382E26)
val KidsTagEdge = Color(0xFFE3D9C4)
val KidsShade = Color(0xFF321E46)
val KidsWheel = Color(0xFF3B3148)
val KidsSpoke = Color(0xFF6A5F7A)
val KidsSteel = listOf(Color(0xFFF4EEF8), Color(0xFFA79FB5))

val KidsWindows = listOf(
    listOf(Color(0xFFFFE9A8), Color(0xFFFFC24B)),
    listOf(Color(0xFFCFF3FF), Color(0xFF6FCBF0)),
    listOf(Color(0xFFFFD9E6), Color(0xFFFF9DBC)),
    listOf(Color(0xFFDDF7C8), Color(0xFF8FD46A)),
    listOf(Color(0xFFE7DBFF), Color(0xFFB79BF5)),
    listOf(Color(0xFFFFDCC2), Color(0xFFFF9E6B)),
)
val KidsCardBack = listOf(Color(0xFF8E7BE8), Color(0xFF5B47C2))
val KidsBlanket = listOf(Color(0xFFA596E8), Color(0xFF6C5BC4))
val KidsLamp = listOf(Color(0xFFFFE9A8), Color(0xFFE59A4A))
val KidsPennants = listOf(
    Color(0xFFFF6F91),
    Color(0xFFFFC83D),
    Color(0xFF4CC38A),
    Color(0xFF4DA8FF),
    Color(0xFFA06CF5),
    Color(0xFFFF9147),
    Color(0xFF2BC4C4),
    Color(0xFFE85D9E),
    Color(0xFF8BC34A),
)
val KidsWagons = listOf(
    listOf(Color(0xFFFF9E6B), Color(0xFFE85D04)),
    listOf(Color(0xFF7FDFFF), Color(0xFF0089B0)),
    listOf(Color(0xFFFFE27A), Color(0xFFF0A92B)),
    listOf(Color(0xFFB99BFF), Color(0xFF7A5BD6)),
)
