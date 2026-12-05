package com.nuvio.trailersaver;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Curated Cities & Sub-Cities directory for quick TV remote navigation,
 * paired with live global Open-Meteo + Nominatim search in WeatherClient.
 */
public class WeatherLocations {

    public static final class CityGroup {
        public final String cityName;
        public final String regionLabel;
        public final List<WeatherClient.LocationOption> subCities;

        public CityGroup(String cityName, String regionLabel, List<WeatherClient.LocationOption> subCities) {
            this.cityName = cityName;
            this.regionLabel = regionLabel;
            this.subCities = Collections.unmodifiableList(subCities);
        }
    }

    public static List<CityGroup> getDirectory() {
        return Arrays.asList(
            new CityGroup("Colombo & Suburbs", "Western Province, Sri Lanka", Arrays.asList(
                new WeatherClient.LocationOption("Colombo", "City Center, Colombo", 6.9355, 79.8487),
                new WeatherClient.LocationOption("Dehiwala-Mount Lavinia", "Colombo District", 6.8402, 79.8712),
                new WeatherClient.LocationOption("Wellawatte", "Colombo 06", 6.8771, 79.8603),
                new WeatherClient.LocationOption("Bambalapitiya", "Colombo 04", 6.8914, 79.8550),
                new WeatherClient.LocationOption("Kollupitiya", "Colombo 03", 6.9135, 79.8508),
                new WeatherClient.LocationOption("Nugegoda", "Colombo District", 6.8735, 79.8899),
                new WeatherClient.LocationOption("Maharagama", "Colombo District", 6.8480, 79.9265),
                new WeatherClient.LocationOption("Sri Jayawardenepura Kotte", "Colombo District", 6.8941, 79.9025),
                new WeatherClient.LocationOption("Battaramulla", "Colombo District", 6.9016, 79.9182),
                new WeatherClient.LocationOption("Borella", "Colombo 08", 6.9177, 79.8742),
                new WeatherClient.LocationOption("Moratuwa", "Colombo District", 6.7730, 79.8816),
                new WeatherClient.LocationOption("Wattala", "Gampaha District", 6.9892, 79.8917)
            )),
            new CityGroup("Kandy & Central", "Central Province, Sri Lanka", Arrays.asList(
                new WeatherClient.LocationOption("Kandy", "City Center, Kandy", 7.2906, 80.6337),
                new WeatherClient.LocationOption("Peradeniya", "Kandy District", 7.2699, 80.5938),
                new WeatherClient.LocationOption("Katugastota", "Kandy District", 7.3303, 80.6258),
                new WeatherClient.LocationOption("Gampola", "Kandy District", 7.1643, 80.5696),
                new WeatherClient.LocationOption("Matale", "Central Province", 7.4675, 80.6234),
                new WeatherClient.LocationOption("Nuwara Eliya", "Central Province", 6.9497, 80.7891)
            )),
            new CityGroup("Galle, Negombo & Other Cities", "Sri Lanka", Arrays.asList(
                new WeatherClient.LocationOption("Galle", "Southern Province", 6.0535, 80.2210),
                new WeatherClient.LocationOption("Matara", "Southern Province", 5.9549, 80.5550),
                new WeatherClient.LocationOption("Negombo", "Western Province", 7.2008, 79.8737),
                new WeatherClient.LocationOption("Gampaha", "Western Province", 7.0917, 79.9942),
                new WeatherClient.LocationOption("Kurunegala", "North Western Province", 7.4863, 80.3623),
                new WeatherClient.LocationOption("Jaffna", "Northern Province", 9.6615, 80.0255),
                new WeatherClient.LocationOption("Trincomalee", "Eastern Province", 8.5874, 81.2152),
                new WeatherClient.LocationOption("Batticaloa", "Eastern Province", 7.7170, 81.7000)
            )),
            new CityGroup("Dubai & UAE", "United Arab Emirates", Arrays.asList(
                new WeatherClient.LocationOption("Dubai", "Downtown Dubai", 25.2048, 55.2708),
                new WeatherClient.LocationOption("Dubai Marina", "Dubai", 25.0805, 55.1403),
                new WeatherClient.LocationOption("Deira", "Dubai", 25.2697, 55.3095),
                new WeatherClient.LocationOption("Jumeirah", "Dubai", 25.2116, 55.2494),
                new WeatherClient.LocationOption("Abu Dhabi", "Abu Dhabi", 24.4539, 54.3773),
                new WeatherClient.LocationOption("Sharjah", "Sharjah", 25.3463, 55.4209)
            )),
            new CityGroup("London & Boroughs", "United Kingdom", Arrays.asList(
                new WeatherClient.LocationOption("London", "Central London", 51.5074, -0.1278),
                new WeatherClient.LocationOption("Westminster", "London", 51.4975, -0.1357),
                new WeatherClient.LocationOption("Canary Wharf", "East London", 51.5054, -0.0235),
                new WeatherClient.LocationOption("Croydon", "South London", 51.3762, -0.0982),
                new WeatherClient.LocationOption("Manchester", "Greater Manchester", 53.4808, -2.2426),
                new WeatherClient.LocationOption("Birmingham", "West Midlands", 52.4862, -1.8904)
            )),
            new CityGroup("New York & Los Angeles", "United States", Arrays.asList(
                new WeatherClient.LocationOption("Manhattan", "New York City", 40.7831, -73.9712),
                new WeatherClient.LocationOption("Brooklyn", "New York City", 40.6782, -73.9442),
                new WeatherClient.LocationOption("Queens", "New York City", 40.7282, -73.7949),
                new WeatherClient.LocationOption("Los Angeles", "California", 34.0522, -118.2437),
                new WeatherClient.LocationOption("Santa Monica", "Los Angeles", 34.0195, -118.4912),
                new WeatherClient.LocationOption("Beverly Hills", "Los Angeles", 34.0736, -118.4004)
            )),
            new CityGroup("India, Singapore & SE Asia", "Asia", Arrays.asList(
                new WeatherClient.LocationOption("Chennai", "Tamil Nadu, India", 13.0827, 80.2707),
                new WeatherClient.LocationOption("Kochi", "Kerala, India", 9.9312, 76.2673),
                new WeatherClient.LocationOption("Mumbai", "Maharashtra, India", 19.0760, 72.8777),
                new WeatherClient.LocationOption("Bengaluru", "Karnataka, India", 12.9716, 77.5946),
                new WeatherClient.LocationOption("Singapore", "Singapore", 1.3521, 103.8198),
                new WeatherClient.LocationOption("Jakarta", "Indonesia", -6.2088, 106.8456),
                new WeatherClient.LocationOption("Kuala Lumpur", "Malaysia", 3.1390, 101.6869)
            ))
        );
    }
}
