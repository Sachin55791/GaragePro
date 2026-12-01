package com.garagepro.domain;

/** Small geo helpers kept free of Spring so they can be unit-tested directly. */
public final class GeoUtils {
    private static final double EARTH_RADIUS_KM = 6371.0088;

    private GeoUtils() {}

    public static boolean validLatitude(Double lat) {
        return lat != null && !lat.isNaN() && lat >= -90.0 && lat <= 90.0;
    }

    public static boolean validLongitude(Double lng) {
        return lng != null && !lng.isNaN() && lng >= -180.0 && lng <= 180.0;
    }

    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_KM * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
