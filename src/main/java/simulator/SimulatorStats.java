package simulator;

import java.util.concurrent.atomic.AtomicInteger;

public class SimulatorStats {
    public static final AtomicInteger connected = new AtomicInteger(0);
    public static final AtomicInteger messagesSent = new AtomicInteger(0);
    public static final AtomicInteger errors = new AtomicInteger(0);
}