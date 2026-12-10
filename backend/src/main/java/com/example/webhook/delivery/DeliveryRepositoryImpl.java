package com.example.webhook.delivery;

import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.delivery.entity.DeliveryStatus;
import com.example.webhook.event.entity.Event;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dynamic Criteria API query for user deliveries so optional filters are omitted
 * rather than bound as untyped NULL parameters in PostgreSQL.
 */
public class DeliveryRepositoryImpl implements DeliveryRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Page<Delivery> findUserDeliveries(
            UUID userId,
            DeliveryStatus status,
            UUID endpointId,
            String eventType,
            Instant from,
            Instant to,
            Pageable pageable
    ) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();

        CriteriaQuery<Delivery> query = cb.createQuery(Delivery.class);
        Root<Delivery> delivery = query.from(Delivery.class);
        Root<Event> event = query.from(Event.class);

        List<Predicate> predicates = buildPredicates(cb, delivery, event, userId, status, endpointId, eventType, from, to);
        query.select(delivery)
                .where(predicates.toArray(Predicate[]::new))
                .orderBy(cb.desc(delivery.get("createdAt")));

        TypedQuery<Delivery> typedQuery = entityManager.createQuery(query);
        typedQuery.setFirstResult((int) pageable.getOffset());
        typedQuery.setMaxResults(pageable.getPageSize());
        List<Delivery> results = typedQuery.getResultList();

        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Delivery> countDelivery = countQuery.from(Delivery.class);
        Root<Event> countEvent = countQuery.from(Event.class);
        List<Predicate> countPredicates = buildPredicates(
                cb, countDelivery, countEvent, userId, status, endpointId, eventType, from, to
        );
        countQuery.select(cb.count(countDelivery))
                .where(countPredicates.toArray(Predicate[]::new));
        long total = entityManager.createQuery(countQuery).getSingleResult();

        return new PageImpl<>(results, pageable, total);
    }

    private List<Predicate> buildPredicates(
            CriteriaBuilder cb,
            Root<Delivery> delivery,
            Root<Event> event,
            UUID userId,
            DeliveryStatus status,
            UUID endpointId,
            String eventType,
            Instant from,
            Instant to
    ) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(event.get("id"), delivery.get("eventId")));
        predicates.add(cb.equal(event.get("userId"), userId));

        if (status != null) {
            predicates.add(cb.equal(delivery.get("status"), status));
        }
        if (endpointId != null) {
            predicates.add(cb.equal(delivery.get("endpointId"), endpointId));
        }
        if (eventType != null) {
            predicates.add(cb.equal(event.get("eventType"), eventType));
        }
        if (from != null) {
            predicates.add(cb.greaterThanOrEqualTo(delivery.get("createdAt"), from));
        }
        if (to != null) {
            predicates.add(cb.lessThanOrEqualTo(delivery.get("createdAt"), to));
        }
        return predicates;
    }
}
