package com.talenthub.service;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.*;
import java.util.Optional;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.Test;

class CalDavAndSignatureTest {
    @Test
    void calDavParseLesReponsesXmlReport() throws Exception {
        String mockXml = """
            <D:multistatus xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav">
              <D:response><D:propstat><D:prop>
                <C:calendar-data>BEGIN:VCALENDAR
BEGIN:VEVENT
UID:remote-99
SEQUENCE:3
DTSTART:20270301T140000Z
DTEND:20270301T150000Z
END:VEVENT
END:VCALENDAR</C:calendar-data>
              </D:prop></D:propstat></D:response>
            </D:multistatus>
            """;
        CalDavService service = new CalDavService(null, req -> fakeResponse(req, 207, mockXml));
        var events = service.fetchEvents("https://cal.example.com/dav/user/", "u", "p");
        assertEquals(1, events.size());
        assertEquals("remote-99", events.get(0).uid());
        assertEquals(3, events.get(0).sequence());
    }

    @Test
    void calDavRefuseHttpNonLocalhost() {
        CalDavService service = new CalDavService(null, req -> fakeResponse(req, 200, ""));
        assertThrows(IllegalArgumentException.class, () -> service.fetchEvents("http://evil.example.com/dav", "u", "p"));
    }

    @Test
    void signatureElectroniqueGenereEmpreinteSha256Deterministe() {
        var sig = new ElectronicSignatureService();
        var e1 = sig.createEnvelope("Promesse CDI 15000 MAD", "yousign");
        var e2 = sig.createEnvelope("Promesse CDI 15000 MAD", "yousign");
        assertEquals(e1.sha256(), e2.sha256());
        assertEquals(64, e1.sha256().length());
        assertNotEquals(e1.envelopeId(), e2.envelopeId());
        assertEquals("yousign", e1.provider());
    }

    private static HttpResponse<String> fakeResponse(HttpRequest req, int code, String body) {
        return new HttpResponse<>() {
            public int statusCode() { return code; }
            public HttpRequest request() { return req; }
            public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
            public HttpHeaders headers() { return HttpHeaders.of(java.util.Map.of(), (a, b) -> true); }
            public String body() { return body; }
            public Optional<SSLSession> sslSession() { return Optional.empty(); }
            public URI uri() { return req.uri(); }
            public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
        };
    }
}
