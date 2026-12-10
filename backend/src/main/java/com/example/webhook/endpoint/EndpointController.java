package com.example.webhook.endpoint;

import com.example.webhook.auth.AuthenticatedUser;
import com.example.webhook.endpoint.dto.CreateEndpointRequest;
import com.example.webhook.endpoint.dto.EndpointResponse;
import com.example.webhook.endpoint.dto.EndpointStatsResponse;
import com.example.webhook.endpoint.dto.UpdateEndpointRequest;
import com.example.webhook.endpoint.dto.UpdateSubscriptionsRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/endpoints")
public class EndpointController {

    private final EndpointService endpointService;

    public EndpointController(EndpointService endpointService) {
        this.endpointService = endpointService;
    }

    @PostMapping
    public ResponseEntity<EndpointResponse> createEndpoint(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody CreateEndpointRequest request
    ) {
        EndpointResponse response = endpointService.createEndpoint(currentUser.userId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<EndpointResponse>> listEndpoints(
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(endpointService.listEndpoints(currentUser.userId()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<EndpointResponse> getEndpoint(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(endpointService.getEndpoint(currentUser.userId(), id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<EndpointResponse> updateEndpoint(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateEndpointRequest request
    ) {
        return ResponseEntity.ok(endpointService.updateEndpoint(currentUser.userId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteEndpoint(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id
    ) {
        endpointService.deleteEndpoint(currentUser.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/subscriptions")
    public ResponseEntity<EndpointResponse> updateSubscriptions(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateSubscriptionsRequest request
    ) {
        return ResponseEntity.ok(endpointService.updateSubscriptions(currentUser.userId(), id, request));
    }

    @GetMapping("/{id}/stats")
    public ResponseEntity<EndpointStatsResponse> getEndpointStats(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(endpointService.getEndpointStats(currentUser.userId(), id));
    }
}
