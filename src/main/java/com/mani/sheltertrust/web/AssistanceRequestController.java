package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.request.AssistanceExtractionRequest;
import com.mani.sheltertrust.dto.request.CreateAssistanceRequest;
import com.mani.sheltertrust.dto.request.RequestLocationUpdate;
import com.mani.sheltertrust.dto.response.AssistanceRequestResponse;
import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft;
import com.mani.sheltertrust.extraction.AssistanceExtractionService;
import com.mani.sheltertrust.service.AssistanceRequestService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/assistance-requests")
@Tag(name = "Assistance requests", description = "Requires OUTREACH_WORKER. Requests are scoped to their submitter.")
@SecurityRequirement(name = "bearerAuth")
public class AssistanceRequestController {
    private final AssistanceRequestService requests;

    private final AssistanceExtractionService extraction;

    public AssistanceRequestController(AssistanceRequestService requests, AssistanceExtractionService extraction) {
        this.requests = requests;
        this.extraction = extraction;
    }

    @PostMapping("/extract")
    public ResponseEntity<AssistanceExtractionDraft> extract(@AuthenticationPrincipal Jwt principal,
                                                             @Valid @RequestBody AssistanceExtractionRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(extraction.extract(Actor.id(principal), request.description()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AssistanceRequestResponse create(@AuthenticationPrincipal Jwt principal,
                                            @Valid @RequestBody CreateAssistanceRequest request) {
        return requests.createRequest(Actor.id(principal), request);
    }

    @GetMapping
    public List<AssistanceRequestResponse> list(@AuthenticationPrincipal Jwt principal) {
        return requests.listRequestsByWorker(Actor.id(principal));
    }

    @PutMapping("/{id}/location")
    public AssistanceRequestResponse updateLocation(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id,
                                                   @Valid @RequestBody RequestLocationUpdate request) {
        return requests.updateOwnLocation(id, Actor.id(principal), request);
    }

    @GetMapping("/{id}")
    public AssistanceRequestResponse get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return requests.getOwnRequest(id, Actor.id(principal));
    }
}
