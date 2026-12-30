package com.dewijones92.totum.parts

enum class PartWay(val words: String, val leavesOnBack: Boolean) {
    LIBRARY("the Library", leavesOnBack = false),
    WHATS_NEW_CARD("the card of what is new", leavesOnBack = false),
    SETTINGS_SEARCH("the settings search", leavesOnBack = false),
    OWN_ICON("its own icon", leavesOnBack = true),
    LINK("a link from outside", leavesOnBack = true),
}
