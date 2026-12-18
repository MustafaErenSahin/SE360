package app;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class TestPassenger {
    public static void main(String[] args) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", 9090);
                PrintWriter out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {

            out.println("REGISTER_PASSENGER|yolcu1");
            String line;
            while ((line = in.readLine()) != null) {
                System.out.println("Sunucudan: " + line);
            }
        }
    }
}