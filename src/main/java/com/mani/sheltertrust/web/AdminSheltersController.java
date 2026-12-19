package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.request.AdminShelterRequest;
import com.mani.sheltertrust.dto.response.AdminShelterResponse;
import com.mani.sheltertrust.dto.response.CoordinatorOption;
import com.mani.sheltertrust.dto.response.ShelterResponse;
import com.mani.sheltertrust.service.ShelterService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/shelters")
public class AdminSheltersController {
    private final ShelterService shelters;

    public AdminSheltersController(ShelterService shelters) {
        this.shelters = shelters;
    }

    @GetMapping
    public ResponseEntity<List<AdminShelterResponse>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(shelters.listForAdmin());
    }

    @GetMapping("/available-coordinators")
    public ResponseEntity<List<CoordinatorOption>> availableCoordinators() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(shelters.listAvailableCoordinators());
    }

    @PostMapping
    public ResponseEntity<ShelterResponse> register(@Valid @RequestBody AdminShelterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(shelters.registerShelter(request.coordinatorId(), request.shelter()));
    }
}
