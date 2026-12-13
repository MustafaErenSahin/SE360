package server;

import db.DatabaseManager;
import model.DriverLocation;

import java.net.ServerSocket;
import java.net.Socket;

public class TransportServer {

    private static final int PORT = 9090;
    private final DatabaseManager db;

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
    }

    public static void main(String[] args) {
        TransportServer server = new TransportServer();
        server.start();
    }
}
