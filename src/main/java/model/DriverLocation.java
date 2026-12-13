package model;

public class DriverLocation {
    private final double latitude;
    private final double longitude;

    public DriverLocation(double latitude, double longitude) {
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public String toProtocolMessage(String driverId) {
        return "DRIVER_LOC|" + driverId + "|" + latitude + "|" + longitude;
    }
}
