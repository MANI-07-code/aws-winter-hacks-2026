package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.CreateAssistanceRequest;
import com.mani.sheltertrust.dto.response.AssistanceRequestResponse;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.entities.AssistanceRequest;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import com.mani.sheltertrust.repositories.AssistanceRequestRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class AssistanceRequestService {
    private final AssistanceRequestRepository requests;
    private final AppUsersService users;

    public AssistanceRequestService(AssistanceRequestRepository requests, AppUsersService users) {
        this.requests = requests;
        this.users = users;
    }

    @Transactional
    public @Valid AssistanceRequestResponse createRequest(@NotNull UUID workerId,
                                                         @NotNull @Valid CreateAssistanceRequest request) {
        AppUsers worker = users.findUser(workerId);
        if (worker.getRole() != Role.OUTREACH_WORKER) {
            throw new UnauthorizedOperationException("Only outreach workers can submit assistance requests");
        }
        if (request.elderlyCount() > request.totalPeople()) {
            throw new InvalidBusinessOperationException("Elderly count cannot exceed total people");
        }
        if (request.wheelchairUsers() > request.totalPeople()) {
            throw new InvalidBusinessOperationException("Wheelchair users cannot exceed total people");
        }

        AssistanceRequest assistance = new AssistanceRequest();
        assistance.setWorker(worker);
        assistance.setLocation(request.location());
        assistance.setTotalPeople(request.totalPeople());
        assistance.setElderlyCount(request.elderlyCount());
        assistance.setWheelchairUsers(request.wheelchairUsers());
        assistance.setAvailableVehicles(request.availableVehicles());
        assistance.setAdditionalNotes(request.additionalNotes());
        AssistanceRequest saved = requests.save(assistance);
        WorkflowLockOrder.inserted(WorkflowLockOrder.Row.REQUEST, saved.getId());
        return AssistanceRequestResponse.from(saved);
    }

    public @Valid AssistanceRequestResponse getRequestById(@NotNull UUID requestId) {
        return requests.findById(requestId)
                .map(AssistanceRequestResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Assistance request not found: " + requestId));
    }

    public AssistanceRequestResponse getOwnRequest(UUID requestId, UUID workerId) {
        return requests.findByIdAndWorkerId(requestId, workerId).map(AssistanceRequestResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Assistance request not found"));
    }

    public List<@Valid AssistanceRequestResponse> listRequests() {
        return requests.findAll().stream().map(AssistanceRequestResponse::from).toList();
    }

    public List<@Valid AssistanceRequestResponse> listRequestsByWorker(@NotNull UUID workerId) {
        users.findUser(workerId);
        return requests.findAllByWorkerId(workerId).stream().map(AssistanceRequestResponse::from).toList();
    }
}
