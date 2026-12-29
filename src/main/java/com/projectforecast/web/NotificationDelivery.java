package com.projectforecast.web;

import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import com.projectforecast.web.NotificationQueue.Batch;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@Profile("local-web")
class NotificationDelivery {
    private final JdbcClient db;
    private final NotificationQueue queue;
    private final int port;
    private final WebPush push;
    private final AtomicBoolean running = new AtomicBoolean();

    NotificationDelivery(JdbcClient db, NotificationQueue queue, @Value("${forecast.notifications.smtp-port:0}") int port,
                         @Value("${forecast.notifications.push:false}") boolean enabled,
                         @Value("${forecast.accounts-file}") Path accounts) throws Exception {
        this.db = db;
        this.queue = queue;
        this.port = port;
        push = enabled ? new WebPush(accounts.resolveSibling("notification.key")) : null;
    }

    boolean emailAvailable() { return port > 0 && port <= 65535; }
    boolean pushAvailable() { return push != null; }
    boolean accepts(String endpoint) { return pushAvailable() && WebPush.allowed(endpoint); }
    String publicKey() { return push == null ? null : push.publicKey; }

    @Scheduled(fixedDelayString = "PT5S")
    void poll() {
        if ((!emailAvailable() && !pushAvailable()) || !running.compareAndSet(false, true)) return;
        Thread.startVirtualThread(() -> {
            try {
                db.sql("""
                        update market_notification set email_left=0,push_left=0,
                            email_changed=case when email_left>0 then now() else email_changed end,
                            push_changed=case when push_left>0 then now() else push_changed end,
                            email_state=case when email_left>0 then 'Expired' else email_state end,
                            push_state=case when push_left>0 then 'Expired' else push_state end
                        where (email_left>0 or push_left>0) and occurred_at<clock_timestamp()-interval '48 hours'
                        """).update();
                for (int i = 0; i < 10; i++) {
                    var next = queue.claim(Instant.now(), emailAvailable(), pushAvailable());
                    if (next == null) break;
                    send(next);
                }
            } finally {
                running.set(false);
            }
        });
    }

    void send(Batch job) {
        if (!queue.stillEligible(job, Instant.now())) {
            queue.defer(job);
            return;
        }
        if (job.email()) {
            try {
                mail(port, job);
                queue.accepted(job);
            } catch (Exception failure) {
                queue.failed(job); // Transport errors can contain private addresses.
            }
        } else if (job.endpoint() != null && accepts(job.endpoint())) {
            try (var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(4)).build()) {
                int status = client.send(push.request(job.endpoint()), HttpResponse.BodyHandlers.discarding()).statusCode();
                if (status == 404 || status == 410) {
                    db.sql("""
                            with expired as (
                                update notification_settings set push_endpoint=null
                                where trader_id=:actor and push_endpoint=:endpoint returning trader_id)
                            update market_notification set push_left=0,push_state='Device expired',push_changed=now()
                            where trader_id in (select trader_id from expired) and (push_left>0 or push_state='Sending')
                            """)
                            .param("actor", job.actor()).param("endpoint", job.endpoint()).update();
                }
                if (status / 100 == 2) queue.accepted(job);
                else queue.failed(job);
            } catch (InterruptedException interrupted) {
                queue.failed(job);
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                queue.failed(job); // Never log a capability URL or signing headers.
            }
        }
    }

    static void mail(int port, Batch job) throws Exception {
        if (!job.actor().matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException();
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.host", "127.0.0.1");
        properties.setProperty("mail.smtp.port", Integer.toString(port));
        properties.setProperty("mail.smtp.localhost", "localhost");
        for (String timeout : new String[]{"timeout","connectiontimeout","writetimeout"})
            properties.setProperty("mail.smtp." + timeout, "3000");
        var message = new MimeMessage(Session.getInstance(properties));
        message.setFrom(new InternetAddress("alerts@forecast.test"));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress(job.actor() + "@forecast.test"));
        message.setSubject(job.digest() ? "Project Forecast | Your daily watchlist digest" : "Project Forecast | Watchlist update");
        message.setText("Local simulation\n\n" + job.content()
                + "\n\nManage these alerts in Updates > Notification preferences.", "UTF-8");
        Transport.send(message);
    }
}
