import { render, screen, waitFor } from '@testing-library/react';
import { vi } from 'vitest';
import App from '../App';
import { analyticsService } from '../services/analyticsService';
import { setStoredToken } from '../services/apiClient';
import { authService } from '../services/authService';

describe('App protected routes', () => {
  afterEach(() => {
    setStoredToken(null);
    vi.restoreAllMocks();
  });

  it('shows AuthPage when no token is stored', () => {
    render(<App />);
    expect(screen.getByText('Webhook Delivery Platform')).toBeInTheDocument();
  });

  it('loads dashboard when stored token is valid', async () => {
    setStoredToken('fake-jwt');
    vi.spyOn(authService, 'me').mockResolvedValue({
      id: 'u1',
      name: 'Alice',
      email: 'alice@example.com'
    });
    vi.spyOn(analyticsService, 'overview').mockResolvedValue({
      totalEvents: 3,
      totalDeliveries: 5,
      successfulDeliveries: 4,
      failedDeliveries: 0,
      deadLetterDeliveries: 1,
      pendingDeliveries: 0,
      averageResponseTimeMs: 40,
      recentFailures: []
    });
    vi.spyOn(analyticsService, 'endpoints').mockResolvedValue([]);

    render(<App />);

    await waitFor(() => expect(screen.getByText('Analytics Overview')).toBeInTheDocument());
    expect(screen.getByText('alice@example.com')).toBeInTheDocument();
  });
});
