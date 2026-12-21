package simulator;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class RouteLoader {
    public static final String[] ROUTE_NAMES = {
            "alsancak", "bornova", "buca", "gaziemir", "karsiyaka", "narlidere"
    };

    public static List<double[]> load(String name) throws IOException {
        List<double[]> points = new ArrayList<>();
        InputStream stream = RouteLoader.class.getResourceAsStream("/routes/" + name + ".csv");
        if (stream == null) {
            throw new IOException("Route file not found: " + name);
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue; // skip comments and blank lines
                }
                String[] parts = line.split(",");
                double lat = Double.parseDouble(parts[0]);
                double lon = Double.parseDouble(parts[1]);
                points.add(new double[]{lat, lon});
            }
        }
        return points;
    }
}