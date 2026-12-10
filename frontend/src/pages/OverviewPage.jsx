import { useEffect, useState } from 'react';
import StatusBadge from '../components/common/StatusBadge';
import { analyticsService } from '../services/analyticsService';

export default function OverviewPage() {
  const [overview, setOverview] = useState(null);
  const [endpoints, setEndpoints] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  async function loadAnalytics() {
    setLoading(true);
    setError('');
    try {
      const [overviewData, endpointData] = await Promise.all([
        analyticsService.overview(),
        analyticsService.endpoints()
      ]);
      setOverview(overviewData);
      setEndpoints(endpointData);
    } catch (err) {
      setError(err.message || 'Failed to load analytics');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    loadAnalytics();
  }, []);

  if (loading) {
    return <div className="card">Loading analytics...</div>;
  }

  if (error) {
    return (
      <div className="alert alert-error" role="alert">
        <span>{error}</span>
        <button type="button" className="btn btn-secondary" onClick={loadAnalytics}>
          Retry
        </button>
      </div>
    );
  }

  const failedAndDlq = (overview?.failedDeliveries || 0) + (overview?.deadLetterDeliveries || 0);

  return (
    <div className="page-stack">
      <div className="page-header">
        <div>
          <h2>Analytics Overview</h2>
          <p className="muted">Live metrics computed from persisted PostgreSQL delivery records.</p>
        </div>
        <button type="button" className="btn btn-secondary" onClick={loadAnalytics}>
          Refresh
        </button>
      </div>

      <section className="stats-grid" aria-label="Delivery summary metrics">
        <div className="stat-card">
          <span className="stat-label">Total Events</span>
          <strong className="stat-value">{overview?.totalEvents ?? 0}</strong>
        </div>
        <div className="stat-card">
          <span className="stat-label">Successful Deliveries</span>
          <strong className="stat-value text-success">{overview?.successfulDeliveries ?? 0}</strong>
        </div>
        <div className="stat-card">
          <span className="stat-label">Failed / Dead-Letter</span>
          <strong className="stat-value text-danger">{failedAndDlq}</strong>
        </div>
        <div className="stat-card">
          <span className="stat-label">Pending / Processing</span>
          <strong className="stat-value">{overview?.pendingDeliveries ?? 0}</strong>
        </div>
        <div className="stat-card">
          <span className="stat-label">Avg Response Time</span>
          <strong className="stat-value">
            {overview?.averageResponseTimeMs != null
              ? `${Math.round(overview.averageResponseTimeMs)} ms`
              : '—'}
          </strong>
        </div>
      </section>

      <section className="card">
        <h3>Endpoint Success Rates</h3>
        {endpoints.length === 0 ? (
          <p className="muted">No endpoints configured yet.</p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Endpoint</th>
                  <th>Status</th>
                  <th>Total</th>
                  <th>Success</th>
                  <th>Failed / DLQ</th>
                  <th>Success Rate</th>
                  <th>Avg Latency</th>
                </tr>
              </thead>
              <tbody>
                {endpoints.map((ep) => (
                  <tr key={ep.endpointId}>
                    <td>
                      <div className="cell-title">{ep.endpointName}</div>
                      <div className="muted small">{ep.url}</div>
                    </td>
                    <td>
                      <StatusBadge status={ep.status} />
                    </td>
                    <td>{ep.totalDeliveries}</td>
                    <td>{ep.successfulDeliveries}</td>
                    <td>{ep.failedDeliveries + ep.deadLetterDeliveries}</td>
                    <td>{ep.successRatePercent}%</td>
                    <td>
                      {ep.averageResponseTimeMs != null ? `${Math.round(ep.averageResponseTimeMs)} ms` : '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="card">
        <h3>Recent Failure Logs</h3>
        {!overview?.recentFailures?.length ? (
          <p className="muted">No recent delivery failures.</p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Event Type</th>
                  <th>Destination</th>
                  <th>Status</th>
                  <th>Attempts</th>
                  <th>Error</th>
                  <th>Updated</th>
                </tr>
              </thead>
              <tbody>
                {overview.recentFailures.map((item) => (
                  <tr key={item.id}>
                    <td>{item.eventType}</td>
                    <td className="mono small">{item.endpointUrlSnapshot}</td>
                    <td>
                      <StatusBadge status={item.status} />
                    </td>
                    <td>{item.attemptCount}</td>
                    <td className="small">{item.lastError || '—'}</td>
                    <td className="small">{new Date(item.updatedAt).toLocaleString()}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
