package simulator;

import javax.swing.*;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Timer;

public class SimulatorPanel extends JFrame {
    private final JSpinner countSpinner = new JSpinner(new SpinnerNumberModel(30, 1, 200, 1));
    private final JButton startButton = new JButton("Start");
    private final JButton stopButton = new JButton("Stop");
    private final JLabel statusLabel = new JLabel("Status: Idle");
    private final List<VirtualDriver> drivers = new ArrayList<>();
    private final JLabel statsLabel = new JLabel("Connected: 0 | Messages: 0 | Errors: 0");

    public SimulatorPanel() {
        super("SE360 - Simulator");
        setLayout(new FlowLayout());
        add(new JLabel("Drivers:"));
        add(countSpinner);
        add(startButton);
        add(stopButton);
        add(statusLabel);
        add(statsLabel);

        stopButton.setEnabled(false); // nothing to stop at the beginning
        startButton.addActionListener(e -> startSimulation());
        stopButton.addActionListener(e -> stopSimulation());

        setSize(560, 130);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        Timer timer = new Timer(1000, e -> updateStats());
        timer.start();
    }

    private void startSimulation() {
        List<List<double[]>> routes = new ArrayList<>();
        try {
            for (String name : RouteLoader.ROUTE_NAMES) {
                routes.add(RouteLoader.load(name));
            }
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not load routes: " + ex.getMessage());
            return;
        }

        int count = (Integer) countSpinner.getValue();
        for (int i = 1; i <= count; i++) {
            String id = String.format("SIM%03d", i);
            List<double[]> route = routes.get(i % routes.size()); // spread drivers over routes
            VirtualDriver driver = new VirtualDriver(id, route);
            drivers.add(driver);
            new Thread(driver).start();
        }
        statusLabel.setText("Status: " + count + " drivers running");
        startButton.setEnabled(false);
        countSpinner.setEnabled(false);
        stopButton.setEnabled(true);
    }

    private void stopSimulation() {
        for (VirtualDriver driver : drivers) {
            driver.stop();
        }
        drivers.clear();
        statusLabel.setText("Status: Stopped");
        startButton.setEnabled(true);
        countSpinner.setEnabled(true);
        stopButton.setEnabled(false);
    }

    private void updateStats() {
        int connected = SimulatorStats.connected.get();
        int messages = SimulatorStats.messagesSent.get();
        int errors = SimulatorStats.errors.get();
        statsLabel.setText("Connected: " + connected + " | Messages: " + messages + " | Errors: " + errors);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new SimulatorPanel().setVisible(true));
    }
}