package simulator;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RouteLoaderTest {

    @Test
    void loadsAllRoutes() throws IOException {
        for (String name : RouteLoader.ROUTE_NAMES) {
            List<double[]> route = RouteLoader.load(name);
            assertTrue(route.size() > 10, name + " should have many points");
        }
    }

    @Test
    void routeEndsAtCampus() throws IOException {
        List<double[]> route = RouteLoader.load("narlidere");
        double[] last = route.get(route.size() - 1);
        assertEquals(38.3878, last[0], 0.001);
        assertEquals(27.0434, last[1], 0.001);
    }

    @Test
    void missingRouteThrows() {
        assertThrows(IOException.class, () -> RouteLoader.load("does-not-exist"));
    }
}