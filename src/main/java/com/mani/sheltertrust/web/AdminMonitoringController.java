package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.response.AdminMonitoring.*;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.repositories.AdminMonitoringRepository;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AdminMonitoringController {
    private final AdminMonitoringRepository monitoring;

    public AdminMonitoringController(AdminMonitoringRepository monitoring) {
        this.monitoring = monitoring;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<Summary> dashboard() {
        return response(monitoring.summary());
    }

    @GetMapping("/records/users")
    public ResponseEntity<Page<UserRow>> users(@RequestParam(required = false) Role role,
                                               @RequestParam(required = false) @Size(max = 120) String q,
                                               @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        return response(monitoring.users(role, q, page));
    }

    @GetMapping("/records/users/{id}")
    public ResponseEntity<UserRow> user(@PathVariable UUID id) {
        return response(monitoring.user(id));
    }

    @GetMapping("/records/shelters")
    public ResponseEntity<Page<ShelterRow>> shelters(@RequestParam(required = false) @Size(max = 120) String q,
                                                    @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        return response(monitoring.shelters(q, page));
    }

    @GetMapping("/records/shelters/{id}")
    public ResponseEntity<ShelterRow> shelter(@PathVariable UUID id) {
        return response(monitoring.shelter(id));
    }

    @GetMapping("/records/requests")
    public ResponseEntity<Page<RequestRow>> requests(@RequestParam(required = false) UUID workerId,
                                                     @RequestParam(required = false) RequestStatus status,
                                                     @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        return response(monitoring.requests(workerId, status, page));
    }

    @GetMapping("/records/requests/{id}")
    public ResponseEntity<RequestRow> request(@PathVariable UUID id) {
        return response(monitoring.request(id));
    }

    @GetMapping("/records/plans")
    public ResponseEntity<Page<PlanRow>> plans(@RequestParam UUID requestId,
                                              @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        return response(monitoring.plans(requestId, page));
    }

    @GetMapping("/records/accommodations")
    public ResponseEntity<Page<AccommodationRow>> accommodations(@RequestParam(required = false) UUID shelterId,
                                                                 @RequestParam(required = false) UUID planId,
                                                                 @RequestParam(required = false) PlanStatus status,
                                                                 @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        return response(monitoring.accommodations(shelterId, planId, status, page));
    }

    @GetMapping("/records/accommodations/{id}")
    public ResponseEntity<AccommodationRow> accommodation(@PathVariable UUID id) {
        return response(monitoring.accommodation(id));
    }

    @GetMapping("/records/transfers")
    public ResponseEntity<Page<TransferRow>> transfers(@RequestParam(required = false) UUID shelterId,
                                                       @RequestParam(required = false) UUID planId,
                                                       @RequestParam(required = false) Direction direction,
                                                       @RequestParam(required = false) TransferFilter status,
                                                       @RequestParam(defaultValue = "0") @Min(0) @Max(1000) int page) {
        return response(monitoring.transfers(shelterId, planId, direction, status, page));
    }

    @GetMapping("/records/transfers/{id}")
    public ResponseEntity<TransferRow> transfer(@PathVariable UUID id) {
        return response(monitoring.transfer(id));
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
