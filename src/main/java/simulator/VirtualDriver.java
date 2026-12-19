package simulator;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class VirtualDriver implements Runnable {
    private static final double CAMPUS_LAT = 38.3878;
    private static final double CAMPUS_LON = 27.0434;
    private static final double STEP = 0.002; // her adımda ~200 m

    private final String driverId;
    private double lat, lon;
    private volatile boolean running = true;

    public void stop() { running = false; }

    public VirtualDriver(String driverId, double lat, double lon) {
        this.driverId = driverId;
        this.lat = lat;
        this.lon = lon;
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
                double dLat = CAMPUS_LAT - lat;
                double dLon = CAMPUS_LON - lon;
                double distance = Math.sqrt(dLat * dLat + dLon * dLon);

                if (distance < 0.0005) { // kampüse vardı, yeni yerden başla
                    lat = 38.42 + (Math.random() - 0.5) * 0.1;
                    lon = 27.13 + (Math.random() - 0.5) * 0.1;
                } else {
                    double step = Math.min(STEP, distance); // kampüsü geçmesin
                    lat += dLat / distance * step;
                    lon += dLon / distance * step;
                }

                out.println("DRIVER_LOC|" + driverId + "|" + lat + "|" + lon);
                if (out.checkError()) {
                    throw new java.io.IOException("Connection lost");
                }
                SimulatorStats.messagesSent.incrementAndGet();
                System.out.printf("%s -> %.5f, %.5f (remaining: %.4f)%n", driverId, lat, lon, distance);
                Thread.sleep(2000); // 2 saniyede bir
            }
        } catch (Exception e) {
            System.out.println(driverId + " error: " + e.getMessage());
            SimulatorStats.errors.incrementAndGet();
        }finally {
            if(registered){
                SimulatorStats.connected.decrementAndGet();
            }
        }
    }

}