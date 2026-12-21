package model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EtaCalculatorTest {

    private static final double CAMPUS_LAT = 38.3878;
    private static final double CAMPUS_LON = 27.0434;

    @Test
    void samePointIsZero() {
        assertEquals(0.0, EtaCalculator.distanceKm(CAMPUS_LAT, CAMPUS_LON, CAMPUS_LAT, CAMPUS_LON), 1e-9);
        assertEquals(0, EtaCalculator.minutes(CAMPUS_LAT, CAMPUS_LON, CAMPUS_LAT, CAMPUS_LON));
    }

    @Test
    void oneDegreeOfLatitudeIsAbout111Km() {
        double km = EtaCalculator.distanceKm(38.0, 27.0, 39.0, 27.0);
        assertEquals(111.2, km, 0.5);
    }

    @Test
    void distanceIsSymmetric() {
        double there = EtaCalculator.distanceKm(38.4370, 27.1440, CAMPUS_LAT, CAMPUS_LON);
        double back = EtaCalculator.distanceKm(CAMPUS_LAT, CAMPUS_LON, 38.4370, 27.1440);
        assertEquals(there, back, 1e-9);
    }

    @Test
    void minutesAreRoundedUp() {
        // 1 degree of latitude ~ 111.2 km -> at 50 km/h ~ 133.4 min -> 134
        assertEquals(134, EtaCalculator.minutes(38.0, 27.0, 39.0, 27.0));
    }
}