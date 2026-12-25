package dev.example.ecosystem.domain;

/**
 * The diminishing-returns rule: regeneration n refills up to floor(G * retention^n).
 * There is no cap on n: retention &lt; 1 means this decays toward 0 on its own, and once
 * it reaches 0 no further regeneration can ever add anything back.
 */
public final class OrePolicy {

    private OrePolicy() {
    }

    public static int target(int original, double retention, int regeneration) {
        // The epsilon stops results such as 100 * 0.7^2 = 48.999999999 flooring to 48.
        return (int) Math.floor(original * Math.pow(retention, regeneration) + 1e-9);
    }
}
