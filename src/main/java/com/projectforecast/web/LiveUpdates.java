package com.projectforecast.web;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpointConfig;

import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local-web")
class LiveUpdates {
    private final Map<Session, Client> clients = new ConcurrentHashMap<>();
    private final AtomicBoolean practice = new AtomicBoolean();
    private final AtomicBoolean local = new AtomicBoolean();
    private final AtomicBoolean pilot = new AtomicBoolean();

    @GetMapping("/api/live")
    void connect(HttpServletRequest request, HttpServletResponse response, Authentication user)
            throws IOException, DeploymentException {
        String host = request.getHeader("Host");
        HttpSession login = request.getSession(false);
        if (login == null || host == null || !host.matches("(127[.]0[.]0[.]1|localhost):[0-9]{1,5}")
                || !("http://" + host).equals(request.getHeader("Origin"))
                || !"websocket".equalsIgnoreCase(request.getHeader("Upgrade")) || request.getQueryString() != null) {
            response.sendError(403);
            return;
        }
        var container = (ServerContainer) request.getServletContext().getAttribute(ServerContainer.class.getName());
        if (container == null || clients.size() >= 256) {
            response.sendError(503);
            return;
        }
        boolean rehearsal = user.getPrincipal() instanceof LocalSecurity.PilotUser;
        var config = ServerEndpointConfig.Builder.create(Client.class, "/api/live")
                .configurator(new ServerEndpointConfig.Configurator() {
                    @Override
                    public <T> T getEndpointInstance(Class<T> type) {
                        return type.cast(new Client(login, rehearsal));
                    }
                }).build();
        container.upgradeHttpToWebSocket(request, response, config, Map.of());
    }

    void changed(boolean rehearsal) {
        (rehearsal ? pilot : local).set(true);
    }

    @TransactionalEventListener
    void pickSaved(DiscoveryApi.PickSaved event) {
        practice.set(true);
    }

    @Scheduled(fixedDelay = 200)
    void flush() {
        boolean picks = practice.getAndSet(false);
        boolean normal = local.getAndSet(false);
        boolean rehearsal = pilot.getAndSet(false);
        if (normal || rehearsal || picks) clients.forEach((socket, client) -> {
            if (picks && !client.pilot) client.send(socket, "practice");
            if (client.pilot ? rehearsal : normal) client.send(socket, "market");
        });
    }

    @Scheduled(fixedDelay = 12000)
    void heartbeat() {
        clients.forEach((socket, client) -> client.send(socket, "ping"));
    }

    private final class Client extends Endpoint {
        private final HttpSession login;
        private final boolean pilot;

        Client(HttpSession login, boolean pilot) {
            this.login = login;
            this.pilot = pilot;
        }

        @Override
        public void onOpen(Session socket, EndpointConfig config) {
            socket.setMaxTextMessageBufferSize(32);
            socket.setMaxBinaryMessageBufferSize(32);
            socket.getAsyncRemote().setSendTimeout(3000);
            socket.addMessageHandler(String.class, ignored -> disconnect(socket));
            socket.addMessageHandler(java.nio.ByteBuffer.class, ignored -> disconnect(socket));
            clients.put(socket, this);
            send(socket, "ready");
        }

        void send(Session socket, String signal) {
            try {
                login.getCreationTime(); // Invalidated sessions throw without extending their lifetime.
                socket.getAsyncRemote().sendText(signal, result -> {
                    if (!result.isOK()) disconnect(socket);
                });
            } catch (IllegalStateException expired) {
                disconnect(socket);
            }
        }

        private void disconnect(Session socket) {
            clients.remove(socket);
            try {
                socket.close();
            } catch (IOException ignored) {
                // Already disconnected.
            }
        }

        @Override
        public void onClose(Session socket, jakarta.websocket.CloseReason reason) {
            clients.remove(socket);
        }
    }
}
