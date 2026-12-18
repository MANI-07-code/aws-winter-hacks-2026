package com.mani.sheltertrust.location;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.geoplaces.GeoPlacesClient;
import software.amazon.awssdk.services.geoplaces.model.Address;
import software.amazon.awssdk.services.geoplaces.model.GeocodeIntendedUse;
import software.amazon.awssdk.services.geoplaces.model.GeocodeRequest;
import software.amazon.awssdk.services.geoplaces.model.ReverseGeocodeIntendedUse;
import software.amazon.awssdk.services.geoplaces.model.ReverseGeocodeRequest;

import java.util.List;

@Service
@ConditionalOnProperty(name = "sheltertrust.location.provider", havingValue = "aws")
public class AwsGeocodingService {
    private static final int MAX_CANDIDATES = 5;
    private final GeoPlacesClient places;
    private final AwsLocationCalls calls;

    AwsGeocodingService(GeoPlacesClient places, AwsLocationCalls calls) {
        this.places = places;
        this.calls = calls;
    }

    public GeocodeResult geocode(String address) {
        var request = GeocodeRequest.builder().queryText(address.strip())
                .intendedUse(GeocodeIntendedUse.STORAGE).maxResults(MAX_CANDIDATES).build();
        var reply = calls.call(1, () -> places.geocode(request));
        return new GeocodeResult(reply.resultItems().stream().limit(MAX_CANDIDATES)
                .map(item -> candidate(item.address(), item.title(), item.placeId(), item.position())).toList(),
                DistanceSource.AWS_ATTRIBUTION);
    }

    public ReverseResult reverse(GeoPoint point) {
        var request = ReverseGeocodeRequest.builder().queryPosition(point.awsPosition())
                .intendedUse(ReverseGeocodeIntendedUse.STORAGE).maxResults(MAX_CANDIDATES).build();
        var reply = calls.call(1, () -> places.reverseGeocode(request));
        return new ReverseResult(point.latitude(), point.longitude(), reply.resultItems().stream().limit(MAX_CANDIDATES)
                .map(item -> candidate(item.address(), item.title(), item.placeId(), item.position())).toList(),
                DistanceSource.AWS_ATTRIBUTION);
    }

    private static Candidate candidate(Address address, String title, String id, List<Double> position) {
        try {
            GeoPoint point = GeoPoint.fromAws(position);
            String label = address == null || address.label() == null || address.label().isBlank() ? title : address.label();
            return new Candidate(label, point.latitude(), point.longitude(), id);
        } catch (IllegalArgumentException malformed) {
            throw AwsLocationCalls.unavailable();
        }
    }

    public record Candidate(String formattedAddress, double latitude, double longitude, String placeId) {}
    public record GeocodeResult(List<Candidate> candidates, String attributionUrl) {}
    public record ReverseResult(double latitude, double longitude, List<Candidate> candidates, String attributionUrl) {}
}
