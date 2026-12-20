package ui;

import javax.swing.*;
import java.awt.*;
import java.io.PrintWriter;

// Small chat window for one ride. Sends CHAT|rideId|text, shows incoming lines.
public class ChatWindow extends JFrame {

    private final JTextArea history = new JTextArea(); // all messages
    private final JTextField input = new JTextField(); // where we type

    public ChatWindow(int rideId, String title, PrintWriter out) {
        super("Chat – " + title);
        history.setEditable(false);
        history.setLineWrap(true);

        JButton sendBtn = new JButton("Send");
        Runnable sendAction = () -> {
            String text = input.getText().trim();
            if (text.isEmpty())
                return;
            out.println("CHAT|" + rideId + "|" + text);
            input.setText("");
        };
        sendBtn.addActionListener(e -> sendAction.run());
        input.addActionListener(e -> sendAction.run());

        JPanel bottom = new JPanel(new BorderLayout(5, 0));
        bottom.add(input, BorderLayout.CENTER);
        bottom.add(sendBtn, BorderLayout.EAST);

        add(new JScrollPane(history), BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setSize(360, 420);
        setDefaultCloseOperation(HIDE_ON_CLOSE); // closing only hides it, messages stay
    }

    // Called when CHAT|rideId|name|text arrives
    public void addMessage(String name, String text) {
        SwingUtilities.invokeLater(() -> {
            history.append(name + ": " + text + "\n");
        });
    }
}