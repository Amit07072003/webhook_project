import { useEffect, useState } from 'react';
import Pagination from '../components/common/Pagination';
import StatusBadge from '../components/common/StatusBadge';
import { deliveryService } from '../services/deliveryService';

export default function DeadLetterPage() {
  const [pageData, setPageData] = useState({ items: [], page: 0, totalPages: 0, totalElements: 0 });
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [retryingId, setRetryingId] = useState(null);

  async function loadDlq(targetPage = page) {
    setLoading(true);
    setError('');
    try {
      const data = await deliveryService.listDeadLetter(targetPage, 15);
      setPageData(data);
    } catch (err) {
      setError(err.message || 'Failed to load Dead Letter Queue');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    loadDlq(page);
  }, [page]);

  async function handleManualRetry(deliveryId) {
    setError('');
    setNotice('');
    setRetryingId(deliveryId);
    try {
      await deliveryService.manualRetry(deliveryId);
      setNotice(`Delivery ${deliveryId} re-queued for manual retry.`);
      await loadDlq(page);
    } catch (err) {
      setError(err.message || 'Manual retry failed');
    } finally {
      setRetryingId(null);
    }
  }

  return (
    <div className="page-stack">
      <div className="page-header">
        <div>
          <h2>Dead Letter Queue</h2>
          <p className="muted">Deliveries that exhausted retries. Trigger a safe manual retry without losing history.</p>
        </div>
        <button type="button" className="btn btn-secondary" onClick={() => loadDlq(page)}>
          Refresh
        </button>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}
      {notice && (
        <div className="alert alert-success" role="status">
          {notice}
        </div>
      )}

      <section className="card">
        {loading ? (
          <p>Loading Dead Letter Queue...</p>
        ) : pageData.items.length === 0 ? (
          <p className="muted">Dead Letter Queue is empty.</p>
        ) : (
          <>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Event Type</th>
                    <th>Destination</th>
                    <th>Status</th>
                    <th>Attempts</th>
                    <th>Last Error</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {pageData.items.map((d) => (
                    <tr key={d.id}>
                      <td>{d.eventType}</td>
                      <td className="mono small">{d.endpointUrlSnapshot}</td>
                      <td>
                        <StatusBadge status={d.status} />
                      </td>
                      <td>{d.attemptCount}</td>
                      <td className="small">{d.lastError || '—'}</td>
                      <td>
                        <button
                          type="button"
                          className="btn btn-primary btn-sm"
                          disabled={retryingId === d.id}
                          onClick={() => handleManualRetry(d.id)}
                        >
                          {retryingId === d.id ? 'Retrying...' : 'Manual Retry'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <Pagination
              page={pageData.page}
              totalPages={pageData.totalPages}
              totalElements={pageData.totalElements}
              onPageChange={setPage}
            />
          </>
        )}
      </section>
    </div>
  );
}
