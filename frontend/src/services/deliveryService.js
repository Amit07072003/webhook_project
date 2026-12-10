import { apiRequest } from './apiClient';

export const deliveryService = {
  list({ status, endpointId, eventType, from, to, page = 0, size = 20 } = {}) {
    const params = new URLSearchParams();
    params.set('page', String(page));
    params.set('size', String(size));
    if (status) params.set('status', status);
    if (endpointId) params.set('endpointId', endpointId);
    if (eventType) params.set('eventType', eventType);
    if (from) params.set('from', new Date(from).toISOString());
    if (to) params.set('to', new Date(to).toISOString());
    return apiRequest(`/api/v1/deliveries?${params.toString()}`);
  },

  detail(id) {
    return apiRequest(`/api/v1/deliveries/${id}`);
  },

  listDeadLetter(page = 0, size = 20) {
    return apiRequest(`/api/v1/deliveries/dead-letter?page=${page}&size=${size}`);
  },

  manualRetry(id) {
    return apiRequest(`/api/v1/deliveries/${id}/retry`, {
      method: 'POST'
    });
  }
};
