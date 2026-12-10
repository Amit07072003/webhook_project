import { apiRequest } from './apiClient';

export const endpointService = {
  list() {
    return apiRequest('/api/v1/endpoints');
  },

  create(payload) {
    return apiRequest('/api/v1/endpoints', {
      method: 'POST',
      body: payload
    });
  },

  update(id, payload) {
    return apiRequest(`/api/v1/endpoints/${id}`, {
      method: 'PUT',
      body: payload
    });
  },

  updateSubscriptions(id, eventTypes) {
    return apiRequest(`/api/v1/endpoints/${id}/subscriptions`, {
      method: 'PUT',
      body: { eventTypes }
    });
  },

  remove(id) {
    return apiRequest(`/api/v1/endpoints/${id}`, {
      method: 'DELETE'
    });
  },

  stats(id) {
    return apiRequest(`/api/v1/endpoints/${id}/stats`);
  }
};
