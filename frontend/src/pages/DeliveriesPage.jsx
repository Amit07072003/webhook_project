import { useEffect, useState } from 'react';
import Pagination from '../components/common/Pagination';
import StatusBadge from '../components/common/StatusBadge';
import { deliveryService } from '../services/deliveryService';
import { endpointService } from '../services/endpointService';

const STATUS_OPTIONS = [
  '',
  'PENDING',
  'PROCESSING',
  'RETRY_SCHEDULED',
  'SUCCESS',
  'FAILED',
  'DEAD_LETTER',
  'CANCELLED'
];

export default function DeliveriesPage() {
  const [pageData, setPageData] = useState({ items: [], page: 0, totalPages: 0, totalElements: 0 });
  const [endpoints, setEndpoints] = useState([]);
  const [status, setStatus] = useState('');
  const [endpointId, setEndpointId] = useState('');
  const [eventType, setEventType] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const [detail, setDetail] = useState(null);
  const [detailLoading, setDetailLoading] = useState(false);

  useEffect(() => {
    endpointService.list().then(setEndpoints).catch(() => {});
  }, []);

  async function loadDeliveries(targetPage = page) {
    setLoading(true);
    setError('');
    try {
      const data = await deliveryService.list({
        status: status || undefined,
        endpointId: endpointId || undefined,
        eventType: eventType.trim() || undefined,
        from: from || undefined,
        to: to || undefined,
        page: targetPage,
        size: 15
      });
      setPageData(data);
    } catch (err) {
      setError(err.message || 'Failed to load deliveries');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    loadDeliveries(page);
  }, [page, status, endpointId]);

  async function openDetail(deliveryId) {
    setDetailLoading(true);
    try {
      const data = await deliveryService.detail(deliveryId);
      setDetail(data);
    } catch (err) {
      setError(err.message || 'Failed to load delivery detail');
    } finally {
      setDetailLoading(false);
    }
  }

  function handleFilterSubmit(e) {
    e.preventDefault();
    setPage(0);
    loadDeliveries(0);
  }

  return (
    <div className="page-stack">
      <div className="page-header">
        <div>
          <h2>Deliveries</h2>
          <p className="muted">Filter deliveries by status, endpoint, event type, or date range.</p>
        </div>
      </div>

      <section className="card">
        <form onSubmit={handleFilterSubmit} className="filter-bar">
          <div className="form-group">
            <label htmlFor="flt-status">Status</label>
            <select
              id="flt-status"
              value={status}
              onChange={(e) => {
                setStatus(e.target.value);
                setPage(0);
              }}
            >
              {STATUS_OPTIONS.map((opt) => (
                <option key={opt || 'all'} value={opt}>
                  {opt || 'All statuses'}
                </option>
              ))}
            </select>
          </div>

          <div className="form-group">
            <label htmlFor="flt-endpoint">Endpoint</label>
            <select
              id="flt-endpoint"
              value={endpointId}
              onChange={(e) => {
                setEndpointId(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All endpoints</option>
              {endpoints.map((ep) => (
                <option key={ep.id} value={ep.id}>
                  {ep.name}
                </option>
              ))}
            </select>
          </div>

          <div className="form-group">
            <label htmlFor="flt-event">Event Type</label>
            <input
              id="flt-event"
              value={eventType}
              onChange={(e) => setEventType(e.target.value)}
              placeholder="order.created"
            />
          </div>

          <div className="form-group">
            <label htmlFor="flt-from">From</label>
            <input
              id="flt-from"
              type="datetime-local"
              value={from}
              onChange={(e) => setFrom(e.target.value)}
            />
          </div>

          <div className="form-group">
            <label htmlFor="flt-to">To</label>
            <input
              id="flt-to"
              type="datetime-local"
              value={to}
              onChange={(e) => setTo(e.target.value)}
            />
          </div>

          <div className="filter-actions">
            <button type="submit" className="btn btn-primary">
              Apply
            </button>
          </div>
        </form>
      </section>

      <section className="card">
        {error && (
          <div className="alert alert-error" role="alert">
            {error}
          </div>
        )}
        {loading ? (
          <p>Loading deliveries...</p>
        ) : pageData.items.length === 0 ? (
          <p className="muted">No deliveries match the selected filters.</p>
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
                    <th>HTTP</th>
                    <th>Latency</th>
                    <th>Updated</th>
                    <th>Details</th>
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
                      <td>{d.lastHttpStatus ?? '—'}</td>
                      <td>{d.responseTimeMs != null ? `${d.responseTimeMs} ms` : '—'}</td>
                      <td className="small">{new Date(d.updatedAt).toLocaleString()}</td>
                      <td>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => openDetail(d.id)}
                          disabled={detailLoading}
                        >
                          Inspect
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

      {detail && (
        <div className="modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="detail-title">
          <div className="modal-card modal-wide">
            <div className="modal-header">
              <h3 id="detail-title">Delivery Attempt History</h3>
              <button type="button" className="btn btn-secondary btn-sm" onClick={() => setDetail(null)}>
                Close
              </button>
            </div>
            <p className="small muted">
              Delivery <span className="mono">{detail.delivery.id}</span> —{' '}
              <StatusBadge status={detail.delivery.status} />
            </p>
            {detail.attempts.length === 0 ? (
              <p className="muted">No delivery attempts recorded yet.</p>
            ) : (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>#</th>
                      <th>Trigger</th>
                      <th>HTTP</th>
                      <th>Latency</th>
                      <th>Error</th>
                      <th>Finished</th>
                    </tr>
                  </thead>
                  <tbody>
                    {detail.attempts.map((a) => (
                      <tr key={a.id}>
                        <td>{a.attemptNumber}</td>
                        <td>{a.triggerType}</td>
                        <td>{a.httpStatus ?? '—'}</td>
                        <td>{a.responseTimeMs != null ? `${a.responseTimeMs} ms` : '—'}</td>
                        <td className="small">{a.errorMessage || '—'}</td>
                        <td className="small">{new Date(a.finishedAt).toLocaleString()}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
