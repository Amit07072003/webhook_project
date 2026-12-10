import { render, screen } from '@testing-library/react';
import { vi } from 'vitest';
import EventsPage from '../pages/EventsPage';
import { eventService } from '../services/eventService';

describe('EventsPage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('shows empty state when no events exist', async () => {
    vi.spyOn(eventService, 'list').mockResolvedValue({
      items: [],
      page: 0,
      size: 10,
      totalElements: 0,
      totalPages: 0
    });

    render(<EventsPage />);
    expect(await screen.findByText('No events ingested yet.')).toBeInTheDocument();
  });

  it('shows error state when event loading fails', async () => {
    vi.spyOn(eventService, 'list').mockRejectedValue(new Error('Network error'));

    render(<EventsPage />);
    expect(await screen.findByText('Network error')).toBeInTheDocument();
  });
});
