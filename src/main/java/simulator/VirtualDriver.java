package simulator;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.List;

public class VirtualDriver implements Runnable {
    private static final double STEP_METERS = 200; // distance per tick (sped up for the demo)

    private final String driverId;
    private final List<double[]> route;
    private int nextIndex;     // index of the next waypoint we drive towards
    private double lat, lon;   // current position
    private volatile boolean running = true;

    public void stop() { running = false; }

    public VirtualDriver(String driverId, List<double[]> route) {
        this.driverId = driverId;
        this.route = route;
        // start somewhere random on the route so drivers on the same route do not overlap
        int start = (int) (Math.random() * (route.size() - 1));
        this.lat = route.get(start)[0];
        this.lon = route.get(start)[1];
        this.nextIndex = start + 1;
    }

    // Approximate distance in meters (good enough for a few km)
    private static double metersBetween(double lat1, double lon1, double lat2, double lon2) {
        double dLat = (lat2 - lat1) * 111_320;
        double dLon = (lon2 - lon1) * 111_320 * Math.cos(Math.toRadians(lat1));
        return Math.sqrt(dLat * dLat + dLon * dLon);
    }

    // Moves STEP_METERS along the route; returns true when the campus is reached
    private boolean moveAlongRoute() {
        double budget = STEP_METERS;
        while (budget > 0 && nextIndex < route.size()) {
            double[] target = route.get(nextIndex);
            double d = metersBetween(lat, lon, target[0], target[1]);
            if (d <= budget) {
                lat = target[0];
                lon = target[1];
                budget -= d;
                nextIndex++;
            } else {
                double fraction = budget / d;
                lat += (target[0] - lat) * fraction;
                lon += (target[1] - lon) * fraction;
                budget = 0;
            }
        }
        return nextIndex >= route.size();
    }

    @Override
    public void run() {
        boolean registered = false;
        try (Socket socket = new Socket("127.0.0.1", 9090);
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {
            out.println("REGISTER_DRIVER|" + driverId);
            String reply = in.readLine();
            if (reply == null || !reply.startsWith("REGISTER_OK")) {
                System.out.println(driverId + " rejected: " + reply);
                return;
            }
            SimulatorStats.connected.incrementAndGet();
            registered = true;
            while (running) {
                boolean arrived = moveAlongRoute();
                if (arrived) { // reached the campus: start the same route again
                    lat = route.get(0)[0];
                    lon = route.get(0)[1];
                    nextIndex = 1;
                }

                out.println("DRIVER_LOC|" + driverId + "|" + lat + "|" + lon);
                if (out.checkError()) {
                    throw new java.io.IOException("Connection lost");
                }
                SimulatorStats.messagesSent.incrementAndGet();
                System.out.printf("%s -> %.5f, %.5f (waypoint %d/%d)%n", driverId, lat, lon, nextIndex, route.size());
                Thread.sleep(2000); // every 2 seconds
            }
        } catch (Exception e) {
            System.out.println(driverId + " error: " + e.getMessage());
            SimulatorStats.errors.incrementAndGet();
        } finally {
            if (registered) {
                SimulatorStats.connected.decrementAndGet();
            }
        }
    }
}