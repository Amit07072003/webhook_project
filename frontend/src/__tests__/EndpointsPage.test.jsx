import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { vi } from 'vitest';
import EndpointsPage from '../pages/EndpointsPage';
import { endpointService } from '../services/endpointService';

describe('EndpointsPage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('validates endpoint creation form and renders endpoints', async () => {
    vi.spyOn(endpointService, 'list').mockResolvedValue([
      {
        id: 'ep1',
        name: 'Orders Hook',
        url: 'http://localhost:9000/orders',
        status: 'ACTIVE',
        rateLimitPerSecond: 10,
        eventTypes: ['order.created']
      }
    ]);

    render(<EndpointsPage />);

    expect(await screen.findByText('Orders Hook')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Create Endpoint' }));
    expect(await screen.findByText('Endpoint name is required')).toBeInTheDocument();
    expect(screen.getByText('Destination URL is required')).toBeInTheDocument();
  });
});
