package com.tomatolive.geocode.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.tomatolive.common.error.ApiException;
import com.tomatolive.common.error.ErrorCode;
import java.net.http.HttpClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Turns a place name into coordinates using OpenStreetMap's Nominatim (no key
 * needed).
 * Nominatim's free usage policy allows at most 1 request/second, so every call
 * is throttled
 * here to that rate — never call this from a loop or from the simulator.
 */
@Service
public class GeocodingService {

    private static final long MIN_INTERVAL_MS = 1100;

    private final RestClient http;
    private final GeocodeProperties props;
    private final Object throttleLock = new Object();
    private volatile long lastCallAt = 0;

    public GeocodingService(GeocodeProperties props) {
        this.props = props;
        HttpClient client = HttpClient.newBuilder().connectTimeout(props.timeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(props.timeout());
        this.http = RestClient.builder().requestFactory(factory).baseUrl(props.baseUrl()).build();
    }

    public GeocodeResult geocode(String query) {
        throttle();
        JsonNode[] results;
        try {
            results = http.get()
                    .uri(uri -> uri.path("/search")
                            .queryParam("q", query)
                            .queryParam("format", "json")
                            .queryParam("limit", "1")
                            .build())
                    .header("User-Agent", props.userAgent())
                    .retrieve()
                    .body(JsonNode[].class);
        } catch (RestClientException e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Geocoding service unavailable: " + e.getMessage());
        }
        if (results == null || results.length == 0) {
            throw new ApiException(ErrorCode.NOT_FOUND, "No location found for '" + query + "'");
        }
        JsonNode first = results[0];
        return new GeocodeResult(
                Double.parseDouble(first.get("lat").asText()),
                Double.parseDouble(first.get("lon").asText()),
                first.path("display_name").asText(query));
    }

    public String reverseGeocode(double latitude, double longitude) {

        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                || latitude < -90 || latitude > 90
                || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("Invalid latitude or longitude");
        }

        throttle();

        JsonNode result;

        try {
            result = http.get()
                    .uri(uri -> uri.path("/reverse")
                            .queryParam("lat", latitude)
                            .queryParam("lon", longitude)
                            .queryParam("format", "json")
                            .build())
                    .header("User-Agent", props.userAgent())
                    .retrieve()
                    .body(JsonNode.class);

        } catch (RestClientException e) {
            throw new ApiException(
                    ErrorCode.INTERNAL_ERROR,
                    "Reverse geocoding service unavailable: " + e.getMessage());
        }

        if (result == null
                || result.hasNonNull("error")
                || result.path("display_name").asText("").isBlank()) {
            throw new ApiException(
                    ErrorCode.NOT_FOUND,
                    "No location found for coordinates: "
                            + latitude + ", " + longitude);
        }

        return result.path("display_name").asText();
    }

    private void throttle() {
        synchronized (throttleLock) {
            long waitMs = MIN_INTERVAL_MS - (System.currentTimeMillis() - lastCallAt);
            if (waitMs > 0) {
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            lastCallAt = System.currentTimeMillis();
        }
    }
}