export default function Pagination({ page, totalPages, totalElements, onPageChange }) {
  if (totalPages <= 1 && totalElements === 0) {
    return null;
  }

  return (
    <div className="pagination">
      <span className="muted">
        Page {page + 1} of {Math.max(1, totalPages)} ({totalElements} total)
      </span>
      <div className="pagination-controls">
        <button
          type="button"
          className="btn btn-secondary"
          disabled={page <= 0}
          onClick={() => onPageChange(page - 1)}
        >
          Previous
        </button>
        <button
          type="button"
          className="btn btn-secondary"
          disabled={page + 1 >= totalPages}
          onClick={() => onPageChange(page + 1)}
        >
          Next
        </button>
      </div>
    </div>
  );
}
