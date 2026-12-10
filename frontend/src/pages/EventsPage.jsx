import { useEffect, useState } from 'react';
import Pagination from '../components/common/Pagination';
import { eventService } from '../services/eventService';

export default function EventsPage() {
  const [pageData, setPageData] = useState({ items: [], page: 0, totalPages: 0, totalElements: 0 });
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const [eventType, setEventType] = useState('order.created');
  const [source, setSource] = useState('ecommerce');
  const [idempotencyKey, setIdempotencyKey] = useState('');
  const [payloadText, setPayloadText] = useState('{\n  "order_id": "ORD1024",\n  "amount": 2500\n}');
  const [submitting, setSubmitting] = useState(false);
  const [formError, setFormError] = useState('');
  const [ingestNotice, setIngestNotice] = useState('');

  async function loadEvents(targetPage = page) {
    setLoading(true);
    setError('');
    try {
      const data = await eventService.list(targetPage, 10);
      setPageData(data);
    } catch (err) {
      setError(err.message || 'Failed to load events');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    loadEvents(page);
  }, [page]);

  async function handleIngest(event) {
    event.preventDefault();
    setFormError('');
    setIngestNotice('');

    if (!eventType.trim() || !source.trim()) {
      setFormError('Event type and source are required.');
      return;
    }

    let parsedPayload;
    try {
      parsedPayload = JSON.parse(payloadText);
    } catch {
      setFormError('Payload must be valid JSON.');
      return;
    }

    setSubmitting(true);
    try {
      const result = await eventService.ingest(
        {
          eventType: eventType.trim(),
          source: source.trim(),
          payload: parsedPayload
        },
        idempotencyKey
      );
      setIngestNotice(
        result.deduplicated
          ? `Idempotent replay: returned existing event ${result.id} (${result.deliveryCount} deliveries).`
          : `Event ${result.id} ingested and queued for ${result.deliveryCount} delivery(s).`
      );
      setPage(0);
      await loadEvents(0);
    } catch (err) {
      setFormError(err.message || 'Failed to ingest event');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="page-stack">
      <div className="page-header">
        <div>
          <h2>Events</h2>
          <p className="muted">Ingest events with optional idempotency keys and inspect event history.</p>
        </div>
      </div>

      <section className="card">
        <h3>Ingest Test Event</h3>
        {formError && (
          <div className="alert alert-error" role="alert">
            {formError}
          </div>
        )}
        {ingestNotice && (
          <div className="alert alert-success" role="status">
            {ingestNotice}
          </div>
        )}
        <form onSubmit={handleIngest} className="grid-form" noValidate>
          <div className="form-group">
            <label htmlFor="ev-type">Event Type</label>
            <input
              id="ev-type"
              value={eventType}
              onChange={(e) => setEventType(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="form-group">
            <label htmlFor="ev-source">Source</label>
            <input
              id="ev-source"
              value={source}
              onChange={(e) => setSource(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="form-group">
            <label htmlFor="ev-idem">Idempotency Key (optional)</label>
            <input
              id="ev-idem"
              value={idempotencyKey}
              onChange={(e) => setIdempotencyKey(e.target.value)}
              placeholder="order-ORD1024"
              disabled={submitting}
            />
          </div>
          <div className="form-group form-span-full">
            <label htmlFor="ev-payload">JSON Payload</label>
            <textarea
              id="ev-payload"
              rows={4}
              className="mono"
              value={payloadText}
              onChange={(e) => setPayloadText(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="form-actions">
            <button type="submit" className="btn btn-primary" disabled={submitting}>
              {submitting ? 'Sending...' : 'Ingest Event'}
            </button>
          </div>
        </form>
      </section>

      <section className="card">
        <h3>Ingested Events</h3>
        {error && (
          <div className="alert alert-error" role="alert">
            {error}
          </div>
        )}
        {loading ? (
          <p>Loading events...</p>
        ) : pageData.items.length === 0 ? (
          <p className="muted">No events ingested yet.</p>
        ) : (
          <>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Event ID</th>
                    <th>Type</th>
                    <th>Source</th>
                    <th>Idempotency Key</th>
                    <th>Deliveries</th>
                    <th>Created</th>
                  </tr>
                </thead>
                <tbody>
                  {pageData.items.map((ev) => (
                    <tr key={ev.id}>
                      <td className="mono small">{ev.id}</td>
                      <td>{ev.eventType}</td>
                      <td>{ev.source}</td>
                      <td className="mono small">{ev.idempotencyKey || '—'}</td>
                      <td>{ev.deliveryCount}</td>
                      <td className="small">{new Date(ev.createdAt).toLocaleString()}</td>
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
