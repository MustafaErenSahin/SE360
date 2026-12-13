package server;

import model.DriverLocation;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class ClientHandler implements Runnable {

    private final Socket clientSocket;
    private final TransportServer server;
    private String driverId;

    public ClientHandler(Socket clientSocket, TransportServer server) {
        this.clientSocket = clientSocket;
        this.server = server;
    }

    @Override
    public void run() {
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(clientSocket.getInputStream(), StandardCharsets.UTF_8))) {

            String message;
            while ((message = in.readLine()) != null) {
                handleMessage(message);
            }
        } catch (Exception ex) {
            System.out.println("İstemci bağlantısı kesildi: " + ex.getMessage());
        } finally {
            if (driverId != null) {
                System.out.println("Sürücü ayrıldı: " + driverId);
            }
            try {
                if (!clientSocket.isClosed()) {
                    clientSocket.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void handleMessage(String message) {
        String[] parts = message.split("\\|");
        if (parts.length == 0) {
            return;
        }

        if ("REGISTER_DRIVER".equals(parts[0]) && parts.length >= 2) {
            driverId = parts[1].trim();
            System.out.println("Sürücü bağlandı: " + driverId);

        } else if ("DRIVER_LOC".equals(parts[0]) && parts.length >= 4) {
            String id = parts[1].trim();
            double lat = Double.parseDouble(parts[2].trim());
            double lon = Double.parseDouble(parts[3].trim());
            server.updateDriverLocation(id, new DriverLocation(lat, lon));
        }
    }
}
