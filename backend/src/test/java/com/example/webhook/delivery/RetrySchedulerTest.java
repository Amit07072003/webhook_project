package com.example.webhook.delivery;

import com.example.webhook.delivery.entity.Delivery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StringRecord;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RetrySchedulerTest {

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private StreamOperations<String, Object, Object> streamOperations;

    private RetryScheduler retryScheduler;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForStream()).thenReturn(streamOperations);
        retryScheduler = new RetryScheduler(deliveryRepository, redisTemplate, "webhook:deliveries", 50);
    }

    @Test
    void enqueuesRecoverableDeliveriesToRedisStream() {
        Delivery d1 = new Delivery(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "http://localhost:9000", Instant.now());
        when(deliveryRepository.findRecoverableDeliveries(any(), any(), eq(PageRequest.of(0, 50))))
                .thenReturn(List.of(d1));
        when(streamOperations.add(any(StringRecord.class))).thenReturn(RecordId.of("1700000000000-0"));

        retryScheduler.enqueueDueRetriesAndRecover();

        verify(streamOperations, times(1)).add(any(StringRecord.class));
    }

    @Test
    void stopsEarlyWhenRedisIsUnavailable() {
        Delivery d1 = new Delivery(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "http://localhost:9000", Instant.now());
        Delivery d2 = new Delivery(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "http://localhost:9000", Instant.now());
        when(deliveryRepository.findRecoverableDeliveries(any(), any(), eq(PageRequest.of(0, 50))))
                .thenReturn(List.of(d1, d2));
        when(streamOperations.add(any(StringRecord.class)))
                .thenThrow(new RedisConnectionFailureException("Redis down"));

        retryScheduler.enqueueDueRetriesAndRecover();

        verify(streamOperations, times(1)).add(any(StringRecord.class));
    }
}
