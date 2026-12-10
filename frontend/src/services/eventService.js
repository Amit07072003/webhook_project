import { apiRequest } from './apiClient';

export const eventService = {
  list(page = 0, size = 20) {
    return apiRequest(`/api/v1/events?page=${page}&size=${size}`);
  },

  ingest(payload, idempotencyKey) {
    const headers = {};
    if (idempotencyKey && idempotencyKey.trim()) {
      headers['Idempotency-Key'] = idempotencyKey.trim();
    }
    return apiRequest('/api/v1/events', {
      method: 'POST',
      body: payload,
      headers
    });
  }
};
