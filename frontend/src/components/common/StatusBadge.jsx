const STATUS_CLASSES = {
  SUCCESS: 'badge badge-success',
  ACTIVE: 'badge badge-success',
  PENDING: 'badge badge-info',
  PROCESSING: 'badge badge-info',
  RETRY_SCHEDULED: 'badge badge-warning',
  INACTIVE: 'badge badge-muted',
  CANCELLED: 'badge badge-muted',
  FAILED: 'badge badge-danger',
  DEAD_LETTER: 'badge badge-danger'
};

export default function StatusBadge({ status }) {
  const className = STATUS_CLASSES[status] || 'badge badge-muted';
  return <span className={className}>{status}</span>;
}
