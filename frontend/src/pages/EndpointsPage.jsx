import { useEffect, useState } from 'react';
import ConfirmDialog from '../components/common/ConfirmDialog';
import StatusBadge from '../components/common/StatusBadge';
import { endpointService } from '../services/endpointService';

export default function EndpointsPage() {
  const [endpoints, setEndpoints] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const [name, setName] = useState('');
  const [url, setUrl] = useState('');
  const [rateLimit, setRateLimit] = useState(10);
  const [eventTypesText, setEventTypesText] = useState('order.created');
  const [submitting, setSubmitting] = useState(false);
  const [formError, setFormError] = useState('');
  const [fieldErrors, setFieldErrors] = useState({});

  const [editingSubId, setEditingSubId] = useState(null);
  const [subInput, setSubInput] = useState('');
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  async function loadEndpoints() {
    setLoading(true);
    setError('');
    try {
      const data = await endpointService.list();
      setEndpoints(data);
    } catch (err) {
      setError(err.message || 'Failed to load endpoints');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    loadEndpoints();
  }, []);

  function parseEventTypes(raw) {
    return raw
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
  }

  async function handleCreate(event) {
    event.preventDefault();
    setFormError('');
    const clientErrors = {};
    if (!name.trim()) clientErrors.name = 'Endpoint name is required';
    if (!url.trim()) clientErrors.url = 'Destination URL is required';
    if (Object.keys(clientErrors).length > 0) {
      setFieldErrors(clientErrors);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await endpointService.create({
        name: name.trim(),
        url: url.trim(),
        rateLimitPerSecond: Number(rateLimit) || 10,
        eventTypes: parseEventTypes(eventTypesText)
      });
      setName('');
      setUrl('');
      setRateLimit(10);
      setEventTypesText('order.created');
      await loadEndpoints();
    } catch (err) {
      setFormError(err.message || 'Failed to create endpoint');
      if (err.fieldErrors) setFieldErrors(err.fieldErrors);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleToggleStatus(endpoint) {
    const nextStatus = endpoint.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    try {
      await endpointService.update(endpoint.id, {
        name: endpoint.name,
        url: endpoint.url,
        status: nextStatus,
        rateLimitPerSecond: endpoint.rateLimitPerSecond
      });
      await loadEndpoints();
    } catch (err) {
      setError(err.message || 'Failed to update endpoint');
    }
  }

  async function handleSaveSubscriptions(endpointId) {
    try {
      await endpointService.updateSubscriptions(endpointId, parseEventTypes(subInput));
      setEditingSubId(null);
      await loadEndpoints();
    } catch (err) {
      setError(err.message || 'Failed to update subscriptions');
    }
  }

  async function handleConfirmDelete() {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await endpointService.remove(deleteTarget.id);
      setDeleteTarget(null);
      await loadEndpoints();
    } catch (err) {
      setError(err.message || 'Failed to deactivate endpoint');
    } finally {
      setDeleting(false);
    }
  }

  return (
    <div className="page-stack">
      <div className="page-header">
        <div>
          <h2>Webhook Endpoints</h2>
          <p className="muted">Configure destination URLs, event subscriptions, and per-endpoint rate limits.</p>
        </div>
      </div>

      <section className="card">
        <h3>Register Endpoint</h3>
        {formError && (
          <div className="alert alert-error" role="alert">
            {formError}
          </div>
        )}
        <form onSubmit={handleCreate} className="grid-form" noValidate>
          <div className="form-group">
            <label htmlFor="ep-name">Name</label>
            <input
              id="ep-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Orders Webhook"
              disabled={submitting}
            />
            {fieldErrors.name && <span className="field-error">{fieldErrors.name}</span>}
          </div>

          <div className="form-group">
            <label htmlFor="ep-url">Destination URL</label>
            <input
              id="ep-url"
              value={url}
              onChange={(e) => setUrl(e.target.value)}
              placeholder="http://localhost:9000/webhooks/orders"
              disabled={submitting}
            />
            {fieldErrors.url && <span className="field-error">{fieldErrors.url}</span>}
          </div>

          <div className="form-group">
            <label htmlFor="ep-rate">Rate Limit (req/s)</label>
            <input
              id="ep-rate"
              type="number"
              min="1"
              max="1000"
              value={rateLimit}
              onChange={(e) => setRateLimit(e.target.value)}
              disabled={submitting}
            />
          </div>

          <div className="form-group">
            <label htmlFor="ep-events">Subscribed Event Types (comma-separated)</label>
            <input
              id="ep-events"
              value={eventTypesText}
              onChange={(e) => setEventTypesText(e.target.value)}
              placeholder="order.created, payment.failed"
              disabled={submitting}
            />
          </div>

          <div className="form-actions">
            <button type="submit" className="btn btn-primary" disabled={submitting}>
              {submitting ? 'Saving...' : 'Create Endpoint'}
            </button>
          </div>
        </form>
      </section>

      <section className="card">
        <h3>Configured Endpoints</h3>
        {error && (
          <div className="alert alert-error" role="alert">
            {error}
          </div>
        )}
        {loading ? (
          <p>Loading endpoints...</p>
        ) : endpoints.length === 0 ? (
          <p className="muted">No endpoints created yet.</p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Name &amp; URL</th>
                  <th>Status</th>
                  <th>Rate Limit</th>
                  <th>Subscriptions</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {endpoints.map((ep) => (
                  <tr key={ep.id}>
                    <td>
                      <div className="cell-title">{ep.name}</div>
                      <div className="mono small">{ep.url}</div>
                    </td>
                    <td>
                      <StatusBadge status={ep.status} />
                    </td>
                    <td>{ep.rateLimitPerSecond}/s</td>
                    <td>
                      {editingSubId === ep.id ? (
                        <div className="inline-edit">
                          <input
                            aria-label="Edit event types"
                            value={subInput}
                            onChange={(e) => setSubInput(e.target.value)}
                          />
                          <button
                            type="button"
                            className="btn btn-primary btn-sm"
                            onClick={() => handleSaveSubscriptions(ep.id)}
                          >
                            Save
                          </button>
                          <button
                            type="button"
                            className="btn btn-secondary btn-sm"
                            onClick={() => setEditingSubId(null)}
                          >
                            Cancel
                          </button>
                        </div>
                      ) : (
                        <div className="chip-list">
                          {ep.eventTypes.length > 0 ? (
                            ep.eventTypes.map((t) => (
                              <span key={t} className="chip">
                                {t}
                              </span>
                            ))
                          ) : (
                            <span className="muted small">None</span>
                          )}
                        </div>
                      )}
                    </td>
                    <td className="action-cell">
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => handleToggleStatus(ep)}
                      >
                        {ep.status === 'ACTIVE' ? 'Deactivate' : 'Activate'}
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => {
                          setEditingSubId(ep.id);
                          setSubInput(ep.eventTypes.join(', '));
                        }}
                      >
                        Subscriptions
                      </button>
                      <button
                        type="button"
                        className="btn btn-danger btn-sm"
                        onClick={() => setDeleteTarget(ep)}
                      >
                        Delete
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        title="Delete Webhook Endpoint"
        message={`Deactivate and remove "${deleteTarget?.name}"? Existing delivery history will be preserved.`}
        confirmLabel="Delete Endpoint"
        busy={deleting}
        onConfirm={handleConfirmDelete}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  );
}
