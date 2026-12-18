package com.mani.sheltertrust.web;

import com.mani.sheltertrust.location.AwsGeocodingService;
import com.mani.sheltertrust.location.GeoPoint;
import com.mani.sheltertrust.location.LocationFailure;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/locations")
@SecurityRequirement(name = "bearerAuth")
public class LocationController {
    private final ObjectProvider<AwsGeocodingService> geocoders;

    public LocationController(ObjectProvider<AwsGeocodingService> geocoders) {
        this.geocoders = geocoders;
    }

    @PostMapping("/geocode")
    public ResponseEntity<AwsGeocodingService.GeocodeResult> geocode(@Valid @RequestBody AddressQuery request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(geocoder().geocode(request.address()));
    }

    @PostMapping("/reverse-geocode")
    public ResponseEntity<AwsGeocodingService.ReverseResult> reverse(@Valid @RequestBody CoordinateQuery request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(geocoder().reverse(new GeoPoint(request.latitude(), request.longitude())));
    }

    private AwsGeocodingService geocoder() {
        AwsGeocodingService service = geocoders.getIfAvailable();
        if (service == null) {
            throw new LocationFailure(LocationFailure.Kind.LOCATION_DISABLED, "Geocoding requires AWS location mode");
        }
        return service;
    }

    public record AddressQuery(@NotBlank @Size(max = 200) @Pattern(regexp = "[^\\p{Cntrl}]+") String address) {}
    public record CoordinateQuery(@NotNull Double latitude, @NotNull Double longitude) {
        @AssertTrue(message = "Latitude and longitude must be finite and within their geographic ranges")
        public boolean isCoordinatesValid() {
            return GeoPoint.validPair(latitude, longitude);
        }
    }
}
