package simulator;

import java.io.PrintWriter;
import java.net.Socket;

public class VirtualDriver implements Runnable {
    private final String driverId;
    private double lat, lon;

    public VirtualDriver(String driverId, double lat, double lon) {
        this.driverId = driverId;
        this.lat = lat;
        this.lon = lon;
    }

    @Override
    public void run() {
        try (Socket socket = new Socket("127.0.0.1", 9090);
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {
            out.println("REGISTER_DRIVER|" + driverId);
            while (true) {
                lat += (Math.random() - 0.5) * 0.001; // biraz hareket et
                lon += (Math.random() - 0.5) * 0.001;
                out.println("DRIVER_LOC|" + driverId + "|" + lat + "|" + lon);
                System.out.println(driverId + " -> " + lat + ", " + lon);
                Thread.sleep(2000); // 2 saniyede bir
            }
        } catch (Exception e) {
            System.out.println(driverId + " hata: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        int sayi = 30;
        for (int i = 1; i <= sayi; i++) {
            String id = String.format("SIM%03d", i);
            double lat = 38.42 + (Math.random() - 0.5) * 0.1;
            double lon = 27.13 + (Math.random() - 0.5) * 0.1;
            new Thread(new VirtualDriver(id, lat, lon)).start();
        }
    }
}
