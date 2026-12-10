import { useEffect, useState } from 'react';
import AppLayout from './components/layout/AppLayout';
import AuthPage from './pages/AuthPage';
import DeadLetterPage from './pages/DeadLetterPage';
import DeliveriesPage from './pages/DeliveriesPage';
import EndpointsPage from './pages/EndpointsPage';
import EventsPage from './pages/EventsPage';
import OverviewPage from './pages/OverviewPage';
import { getStoredToken, setUnauthorizedHandler } from './services/apiClient';
import { authService } from './services/authService';

export default function App() {
  const [user, setUser] = useState(null);
  const [checkingAuth, setCheckingAuth] = useState(true);
  const [activeTab, setActiveTab] = useState('overview');

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null);
    });

    const token = getStoredToken();
    if (!token) {
      setCheckingAuth(false);
      return;
    }

    authService
      .me()
      .then((currentUser) => setUser(currentUser))
      .catch(() => {
        authService.logout();
        setUser(null);
      })
      .finally(() => setCheckingAuth(false));
  }, []);

  function handleLogout() {
    authService.logout();
    setUser(null);
    setActiveTab('overview');
  }

  if (checkingAuth) {
    return (
      <div className="auth-shell">
        <div className="auth-card">Checking session...</div>
      </div>
    );
  }

  if (!user) {
    return <AuthPage onAuthenticated={(authenticatedUser) => setUser(authenticatedUser)} />;
  }

  return (
    <AppLayout user={user} activeTab={activeTab} onTabChange={setActiveTab} onLogout={handleLogout}>
      {activeTab === 'overview' && <OverviewPage />}
      {activeTab === 'endpoints' && <EndpointsPage />}
      {activeTab === 'events' && <EventsPage />}
      {activeTab === 'deliveries' && <DeliveriesPage />}
      {activeTab === 'dlq' && <DeadLetterPage />}
    </AppLayout>
  );
}
