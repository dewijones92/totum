package com.dewijones92.totum.kids

public enum class BakingStep {
    EGGS,
    STIR,
    OVEN,
    ICING,
    FRUIT,
    CANDLES,
    ;

    public val free: Boolean get() = this == ICING || this == FRUIT
}

public data class Baking(
    val step: BakingStep,
    val cake: Cake,
    val candles: Int,
    val cracked: Set<Int> = emptySet(),
    val stirring: Stirring = Stirring(),
    val onTheCake: Set<Int> = emptySet(),
) {
    public val finished: Boolean get() = step == BakingStep.CANDLES && cake.candles >= candles

    public fun crack(egg: Int): Baking {
        if (step != BakingStep.EGGS) return this
        val now = cracked + egg
        return copy(cracked = now, step = if (now.size >= MOST_EGGS) BakingStep.STIR else step)
    }

    public fun stir(at: Dot, middle: Dot): Baking {
        if (step != BakingStep.STIR) return this
        val now = stirring.to(at, middle)
        return copy(stirring = now, step = if (now.done) BakingStep.OVEN else step)
    }

    public fun bake(layers: Int): Baking =
        if (step == BakingStep.OVEN) copy(cake = cake.copy(layers = layers), step = BakingStep.ICING) else this

    public fun decorated(): Baking = when (step) {
        BakingStep.ICING -> copy(step = BakingStep.FRUIT)
        BakingStep.FRUIT -> copy(step = BakingStep.CANDLES)
        else -> this
    }

    public fun candle(which: Int): Baking {
        if (step != BakingStep.CANDLES || finished || which in onTheCake) return this
        return copy(cake = cake.copy(candles = cake.candles + 1), onTheCake = onTheCake + which)
    }

    public companion object {
        public const val MOST_EGGS: Int = 3

        public fun of(voyage: Voyage): Baking {
            val cake = voyage.luggage.cake
            val travelled = voyage.train > Stop.BAKERY
            val step = when {
                !cake.baked -> BakingStep.EGGS
                travelled || cake.candles >= voyage.candles -> BakingStep.ICING
                cake.candles > 0 -> BakingStep.CANDLES
                cake.toppings.isNotEmpty() -> BakingStep.FRUIT
                else -> BakingStep.ICING
            }
            val here = if (travelled) cake.copy(candles = 0) else cake
            return Baking(step, here, voyage.candles, onTheCake = (0 until here.candles).toSet())
        }
    }
}
