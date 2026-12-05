package io.github.sanjayrawatt.loot.market.engine;

public final class Fees {

    private Fees() {
    }

    public static long feeFor(long price, int feeBps) {
        return Math.multiplyExact(price, feeBps) / 10_000;
    }
}
