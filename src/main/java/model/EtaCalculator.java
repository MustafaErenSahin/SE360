package model;

// Estimates how many minutes a driver needs to reach a point.
// Pure math, no network or database, so it is easy to test.
public final class EtaCalculator {

    private static final double EARTH_RADIUS_KM = 6371.0;
    // Average speed in Izmir city traffic (a guess; change it if you like)
    private static final double CITY_SPEED_KMH = 50.0;

    private EtaCalculator() {
        // only static methods, no objects
    }

    // Straight-line distance between two GPS points in km (Haversine formula)
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2) * Math.sin(dLon / 2); // result is radian here
        return EARTH_RADIUS_KM * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)); // distance = radius*radian
    }

    // Minutes to drive that distance at city speed, rounded up (0.2 min -> 1 min)
    public static int minutes(double lat1, double lon1, double lat2, double lon2) {
        double km = distanceKm(lat1, lon1, lat2, lon2);
        double hours = km / CITY_SPEED_KMH;
        return (int) Math.ceil(hours * 60); // hours to minutes - Math.ceil(...) -> round up
    }
}
