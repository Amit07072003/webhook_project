const NAV_ITEMS = [
  { id: 'overview', label: 'Overview' },
  { id: 'endpoints', label: 'Endpoints' },
  { id: 'events', label: 'Events' },
  { id: 'deliveries', label: 'Deliveries' },
  { id: 'dlq', label: 'Dead Letter Queue' }
];

export default function AppLayout({ user, activeTab, onTabChange, onLogout, children }) {
  return (
    <div className="dashboard-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-title">Webhook Platform</span>
          <span className="brand-sub">Delivery &amp; Monitoring</span>
        </div>
        <nav aria-label="Main navigation" className="nav-list">
          {NAV_ITEMS.map((item) => (
            <button
              key={item.id}
              type="button"
              className={`nav-item ${activeTab === item.id ? 'nav-item-active' : ''}`}
              onClick={() => onTabChange(item.id)}
            >
              {item.label}
            </button>
          ))}
        </nav>
        <div className="sidebar-footer">
          <div className="user-pill">
            <strong>{user?.name || 'Developer'}</strong>
            <span>{user?.email}</span>
          </div>
          <button type="button" className="btn btn-secondary btn-full" onClick={onLogout}>
            Sign out
          </button>
        </div>
      </aside>
      <main className="main-content">{children}</main>
    </div>
  );
}
