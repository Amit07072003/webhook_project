import { apiRequest, setStoredToken } from './apiClient';

export const authService = {
  async register(name, email, password) {
    const data = await apiRequest('/api/v1/auth/register', {
      method: 'POST',
      body: { name, email, password },
      skipAuthRedirect: true
    });
    setStoredToken(data.accessToken);
    return data;
  },

  async login(email, password) {
    const data = await apiRequest('/api/v1/auth/login', {
      method: 'POST',
      body: { email, password },
      skipAuthRedirect: true
    });
    setStoredToken(data.accessToken);
    return data;
  },

  async me() {
    return apiRequest('/api/v1/auth/me');
  },

  logout() {
    setStoredToken(null);
  }
};
