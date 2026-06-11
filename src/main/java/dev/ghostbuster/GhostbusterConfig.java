package dev.ghostbuster;

public class GhostbusterConfig {

    private final Ghostbuster plugin;

    // Ping threshold below which players NEVER ghost (they get 0 delay ticks)
    private final int lowPingThresholdMs;

    // For players above the threshold, delay = (ping / pingDivisor) ticks, capped at maxDelayTicks
    private final double pingDivisor;
    private final int maxDelayTicks;

    public GhostbusterConfig(Ghostbuster plugin) {
        this.plugin = plugin;
        reload();

        this.lowPingThresholdMs = plugin.getConfig().getInt("low-ping-threshold-ms", 50);
        this.pingDivisor       = plugin.getConfig().getDouble("ping-divisor", 20.0);
        this.maxDelayTicks     = plugin.getConfig().getInt("max-delay-ticks", 10);
    }

    public void reload() {
        plugin.reloadConfig();
    }

    /**
     * Returns the number of ticks to delay processing a fatal hit for this player's ping.
     * <p>
     * Low-ping players (< threshold): 0 ticks — they never ghost.
     * High-ping players: delay scales with ping, capped at maxDelayTicks.
     */
    public int getDelayTicks(int pingMs) {
        if (pingMs < lowPingThresholdMs) {
            return 0;
        }
        int ticks = (int) Math.ceil(pingMs / pingDivisor);
        return Math.min(ticks, maxDelayTicks);
    }

    public int getLowPingThresholdMs() {
        return lowPingThresholdMs;
    }

    public int getMaxDelayTicks() {
        return maxDelayTicks;
    }
}
