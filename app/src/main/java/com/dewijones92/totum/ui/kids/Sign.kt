package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Language

internal class Sign(val now: Language, val others: List<Language>, val onTurn: (Language?) -> Unit)
