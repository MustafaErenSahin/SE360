package service;

import model.DriverLocation;
import java.io.BufferedReader;
import java.io.InputStreamReader;

public class LaptopLocationService {

    public DriverLocation getClosestLocation() {
        String cmd = "Add-Type -AssemblyName System.Device; " +
                "$w = New-Object System.Device.Location.GeoCoordinateWatcher('High'); $w.Start(); " +
                "for($i=0; $i -lt 20 -and $w.Position.Location.IsUnknown; $i++){ Start-Sleep -Milliseconds 250 } " +
                "$l = $w.Position.Location; $inv = [Globalization.CultureInfo]::InvariantCulture; " +
                "if(-not $l.IsUnknown){ Write-Output ($l.Latitude.ToString($inv)+'|'+$l.Longitude.ToString($inv)) }";

        try {
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command", cmd).start();

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = reader.readLine();
                if (line != null && line.contains("|")) {
                    String[] parts = line.trim().split("\\|");
                    return new DriverLocation(
                            Double.parseDouble(parts[0]),
                            Double.parseDouble(parts[1])
                    );
                }
            }
        } catch (Exception ignored) {}

        return null;
    }
}
