package handler;

import model.DriverLocation;
import server.TransportServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class ClientHandler implements Runnable {

    private final Socket clientSocket;
    private final TransportServer server;
    private String driverId;
    private String passengerId;
    private PrintWriter out;

    public ClientHandler(Socket clientSocket, TransportServer server) {
        this.clientSocket = clientSocket;
        this.server = server;
    }

    @Override
    public void run() {
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(clientSocket.getInputStream(), StandardCharsets.UTF_8))) {

            // autoFlush = true, println hemen gönderir
            out = new PrintWriter(
                    new OutputStreamWriter(clientSocket.getOutputStream(), StandardCharsets.UTF_8), true);

            String message;
            while ((message = in.readLine()) != null) {
                handleMessage(message);
            }
        } catch (Exception ex) {
            System.out.println("İstemci bağlantısı kesildi: " + ex.getMessage());
        } finally {
            if (driverId != null) {
                System.out.println("Sürücü ayrıldı: " + driverId);
                server.removeDriver(driverId);
            }
            if (passengerId != null) {
                System.out.println("Yolcu ayrıldı: " + passengerId);
                server.removePassenger(this);
            }
            try {
                if (!clientSocket.isClosed()) {
                    clientSocket.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    // synchronized: iki sürücü aynı anda konum yollarsa satırlar karışmasın.
    public synchronized boolean send(String msg) {
        if (out == null)
            return false;
        out.println(msg);
        return !out.checkError();
    }

    private void handleMessage(String message) {
        String[] parts = message.split("\\|");
        if (parts.length == 0) {
            return;
        }

        if ("REGISTER_DRIVER".equals(parts[0]) && parts.length >= 2) {
            driverId = parts[1].trim();
            System.out.println("Sürücü bağlandı: " + driverId);

        } else if ("REGISTER_PASSENGER".equals(parts[0]) && parts.length >= 2) { // YENİ
            passengerId = parts[1].trim();
            System.out.println("Yolcu bağlandı: " + passengerId);
            server.addPassenger(this);

        } else if ("DRIVER_LOC".equals(parts[0]) && parts.length >= 4) {
            String id = parts[1].trim();
            if (!id.equals(driverId)) {
                System.out.println("Reddedildi, kayıtsız sürücü id: " + id);
                return;
            }
            try {
                double lat = Double.parseDouble(parts[2].trim());
                double lon = Double.parseDouble(parts[3].trim());
                server.updateDriverLocation(id, new DriverLocation(lat, lon));
            } catch (NumberFormatException ex) {
                System.out.println("Geçersiz konum: " + message);
            }
        }
    }
}