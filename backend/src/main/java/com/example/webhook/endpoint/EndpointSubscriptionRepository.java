package com.example.webhook.endpoint;

import com.example.webhook.endpoint.entity.EndpointSubscription;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EndpointSubscriptionRepository extends JpaRepository<EndpointSubscription, UUID> {

    List<EndpointSubscription> findAllByEndpointId(UUID endpointId);

    List<EndpointSubscription> findAllByEndpointIdIn(Collection<UUID> endpointIds);

    void deleteAllByEndpointId(UUID endpointId);
}
