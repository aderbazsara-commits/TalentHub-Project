package com.talenthub.service;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Analyse par ClamAV (commande INSTREAM). Désactivée si app.clamav.host est vide. */
@Component
public class Antivirus {
    private final String host;

    public Antivirus(@Value("${app.clamav.host:}") String host) { this.host = host; }

    public void check(byte[] data) {
        if (host.isBlank()) return;
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, 3310), 3000);
            socket.setSoTimeout(30_000);
            var out = new DataOutputStream(socket.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            out.writeInt(data.length);
            out.write(data);
            out.writeInt(0);
            out.flush();
            String answer = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
            if (answer.contains("FOUND")) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Fichier refusé par l’antivirus");
            if (!answer.contains("OK")) throw unavailable();
        } catch (IOException e) {
            // en cas de panne, le fichier est refusé plutôt qu'accepté sans contrôle
            throw unavailable();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Antivirus indisponible, réessayez plus tard");
    }
}
