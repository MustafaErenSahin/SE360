package server;

import db.DatabaseManager;
import handler.ClientHandler;
import model.DriverLocation;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class TransportServer {

    private static final int PORT = 9090;
    private final DatabaseManager db;
    private final Set<ClientHandler> passengers = ConcurrentHashMap.newKeySet();
    private final Map<String, DriverLocation> lastLocations = new ConcurrentHashMap<>();

    public TransportServer() {
        this.db = new DatabaseManager();
    }

    public void start() {
        System.out.println("Sunucu " + PORT + " portunda başlatıldı...");

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                Thread thread = new Thread(new ClientHandler(clientSocket, this));
                thread.setDaemon(true);
                thread.start();
            }
        } catch (Exception ex) {
            System.err.println("Sunucu hatası: " + ex.getMessage());
        }
    }

    public void updateDriverLocation(String driverId, DriverLocation location) {
        db.saveDriverLocation(driverId, location);
        lastLocations.put(driverId, location); // son konumu haritaya koy
        broadcastLocations(); // tüm yolculara gönder
    }

    public void addPassenger(ClientHandler handler) {
        passengers.add(handler);
        handler.send(buildLocationsMessage());
    }

    public void removePassenger(ClientHandler handler) {
        passengers.remove(handler);
    }

    public void removeDriver(String driverId) {
        lastLocations.remove(driverId);
        broadcastLocations();
    }

    private String buildLocationsMessage() {
        // Format: LOCATIONS|id,lat,lon;id,lat,lon
        StringBuilder sb = new StringBuilder("LOCATIONS|");
        for (Map.Entry<String, DriverLocation> e : lastLocations.entrySet()) {
            DriverLocation loc = e.getValue();
            sb.append(e.getKey()).append(',')
                    .append(loc.getLatitude()).append(',')
                    .append(loc.getLongitude()).append(';');
        }
        return sb.toString();
    }

    private void broadcastLocations() {
        String msg = buildLocationsMessage();
        for (ClientHandler p : passengers) {
            if (!p.send(msg)) {
                passengers.remove(p);
            }
        }
    }

    public static void main(String[] args) {
        TransportServer server = new TransportServer();
        server.start();
    }
}
