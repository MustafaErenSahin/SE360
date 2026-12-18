package service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

// Talks to the server for login and signup.
// Opens a short connection, sends one line, reads one reply line, closes.
public class AuthService {

    private final String host;
    private final int port;

    public AuthService(String host, int port) {
        this.host = host;
        this.port = port;
    }

    // Reply: "LOGIN_OK|id|studentNo|fullName|role" or "LOGIN_FAIL|reason"
    public String login(String studentNo, String password) throws Exception {
        return sendOnce("LOGIN|" + studentNo + "|" + password);
    }

    // Reply: "SIGNUP_OK|studentNo" or "SIGNUP_FAIL|reason"
    public String signup(String studentNo, String password, String firstName, String lastName,
            String phone, String role) throws Exception {
        return sendOnce("SIGNUP|" + studentNo + "|" + password + "|" + firstName + "|" + lastName + "|"
                + phone + "|" + role);
    }

    private String sendOnce(String line) throws Exception {
        try (Socket socket = new Socket(host, port);
                PrintWriter out = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {

            socket.setSoTimeout(5000); // don't wait forever if the server doesn't answer
            out.println(line);
            String reply = in.readLine();
            if (reply == null) {
                throw new Exception("Server closed the connection");
            }
            return reply;
        }
    }
}
