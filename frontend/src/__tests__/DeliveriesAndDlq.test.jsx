import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { vi } from 'vitest';
import DeadLetterPage from '../pages/DeadLetterPage';
import DeliveriesPage from '../pages/DeliveriesPage';
import { deliveryService } from '../services/deliveryService';
import { endpointService } from '../services/endpointService';

describe('DeliveriesPage and DeadLetterPage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('filters deliveries by status', async () => {
    vi.spyOn(endpointService, 'list').mockResolvedValue([]);
    const listSpy = vi.spyOn(deliveryService, 'list').mockResolvedValue({
      items: [],
      page: 0,
      size: 15,
      totalElements: 0,
      totalPages: 0
    });

    render(<DeliveriesPage />);
    await waitFor(() => expect(listSpy).toHaveBeenCalledTimes(1));

    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'FAILED' } });
    await waitFor(() =>
      expect(listSpy).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'FAILED', page: 0 }))
    );
  });

  it('triggers manual retry on DLQ and refreshes list', async () => {
    const dlqItem = {
      id: 'del-1',
      eventType: 'order.created',
      endpointUrlSnapshot: 'http://localhost:9000/hook',
      status: 'DEAD_LETTER',
      attemptCount: 5,
      lastError: 'HTTP 500'
    };

    const listSpy = vi
      .spyOn(deliveryService, 'listDeadLetter')
      .mockResolvedValueOnce({
        items: [dlqItem],
        page: 0,
        size: 15,
        totalElements: 1,
        totalPages: 1
      })
      .mockResolvedValueOnce({
        items: [],
        page: 0,
        size: 15,
        totalElements: 0,
        totalPages: 0
      });

    const retrySpy = vi.spyOn(deliveryService, 'manualRetry').mockResolvedValue({
      ...dlqItem,
      status: 'PENDING'
    });

    render(<DeadLetterPage />);

    const retryBtn = await screen.findByRole('button', { name: 'Manual Retry' });
    fireEvent.click(retryBtn);

    await waitFor(() => expect(retrySpy).toHaveBeenCalledWith('del-1'));
    await waitFor(() => expect(listSpy).toHaveBeenCalledTimes(2));
    expect(await screen.findByText('Dead Letter Queue is empty.')).toBeInTheDocument();
  });
});
