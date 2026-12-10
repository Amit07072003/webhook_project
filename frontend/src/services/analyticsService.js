import { apiRequest } from './apiClient';

export const analyticsService = {
  overview() {
    return apiRequest('/api/v1/analytics/overview');
  },

  endpoints() {
    return apiRequest('/api/v1/analytics/endpoints');
  }
};
