self.addEventListener('push', event => {
  event.waitUntil(self.registration.showNotification('Project Forecast', {
    body: 'A watchlist update is available. Sign in to view it.',
    tag: 'forecast-updates',
  }));
});

self.addEventListener('notificationclick', event => {
  event.notification.close();
  event.waitUntil(self.clients.openWindow('/#updates'));
});
