package org.schabi.newpipe.extractor.services.youtube.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.schabi.newpipe.extractor.ServiceList.YouTube;

import org.junit.jupiter.api.Test;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException;
import org.schabi.newpipe.extractor.exceptions.PaidContentException;
import org.schabi.newpipe.extractor.exceptions.PrivateContentException;
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException;
import org.schabi.newpipe.extractor.services.youtube.YoutubeTestsUtils;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.List;

import javax.annotation.Nonnull;

class YoutubeStreamExtractorFallbackTest {
    private static final String ID = "it3OtbTxQk0";
    private static final String UNPLAYABLE = player(ID, "UNPLAYABLE", "This video is not available");

    private static String player(final String id, final String status, final String reason) {
        return """
                {"videoDetails":{"videoId":"%s"},"playabilityStatus":{"status":"%s","reason":"%s"}}
                """.formatted(id, status, reason);
    }

    // A second request must not mask a specific restriction, even if the network goes away.
    private static StreamExtractor extractor(final String... responses) throws Exception {
        final var players = List.of(responses).iterator();
        NewPipe.init(new Downloader() {
            @Override
            public Response execute(@Nonnull final Request request) throws IOException {
                if (!players.hasNext()) {
                    throw new SocketTimeoutException();
                }
                final String body = request.url().contains("/visitor_id?")
                        ? "{\"responseContext\":{\"visitorData\":\"test-visitor-data\"}}"
                        : players.next();
                return new Response(200, "OK", null, body, request.url());
            }
        });
        YoutubeTestsUtils.ensureStateless();
        return YouTube.getStreamExtractor(YoutubeStreamExtractorDefaultTest.BASE_URL + ID);
    }

    @Test
    void doesNotRetrySpecificRestrictions() throws Exception {
        assertThrowsExactly(PaidContentException.class,
                extractor(player(ID, "UNPLAYABLE", "This video requires payment"))::fetchPage);
        assertThrowsExactly(AccountTerminatedException.class,
                extractor(player(ID, "UNPLAYABLE", "Account terminated"))::fetchPage);
        assertThrowsExactly(SignInConfirmNotBotException.class,
                extractor(player(ID, "LOGIN_REQUIRED", "Confirm you're not a bot"))::fetchPage);
    }

    @Test
    void doesNotRetryTurkishRestrictions() throws Exception {
        assertThrowsExactly(PaidContentException.class, extractor(player(ID, "UNPLAYABLE",
                "Bu videoyu yalnızca şu seviyedeki kanal üyeleri izleyebilir: Gold"))::fetchPage);
        assertThrowsExactly(GeographicRestrictionException.class, extractor(player(ID,
                "UNPLAYABLE", "Yükleyici, bu videoyu ülkenizde kullanıma sunmadı"))::fetchPage);
    }

    @Test
    void doesNotReplaceCopyrightWithSecondClientFailure() throws Exception {
        for (final String reason : List.of("Blocked due to a copyright claim",
                "Bu video telif hakkı nedeniyle kullanılamıyor")) {
            final var error = assertThrowsExactly(ContentNotAvailableException.class,
                    extractor(player(ID, "UNPLAYABLE", reason))::fetchPage);
            assertTrue(error.getMessage().contains(reason));
        }
    }

    @Test
    void recognizesPrivateReasonOrMessagesIndependently() throws Exception {
        assertThrowsExactly(PrivateContentException.class,
                extractor(player(ID, "LOGIN_REQUIRED", "This video is private"))::fetchPage);
        assertThrowsExactly(PrivateContentException.class, extractor("""
                {"playabilityStatus":{"status":"LOGIN_REQUIRED",
                 "messages":["This is a private video."]}}
                """)::fetchPage);
        assertThrowsExactly(PrivateContentException.class, extractor("""
                {"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Lütfen oturum açın",
                 "messages":["Bu, gizli bir videodur."]}}
                """)::fetchPage);
    }

    @Test
    void recognizesOtherTurkishRestrictions() throws Exception {
        assertThrowsExactly(PaidContentException.class, extractor(player(ID, "UNPLAYABLE",
                "Bu video için ödeme yapmanız gerekiyor"))::fetchPage);
        assertThrowsExactly(SignInConfirmNotBotException.class, extractor(player(ID,
                "LOGIN_REQUIRED", "Bot olmadığınızı doğrulamak için oturum açın"))::fetchPage);
        assertThrowsExactly(AccountTerminatedException.class, extractor(player(ID, "UNPLAYABLE",
                "Yükleyicinin hesabı kapatıldığı için bu video kullanılamıyor"))::fetchPage);
    }

    @Test
    void stillRetriesGenericTurkishUnavailability() throws Exception {
        assertThrowsExactly(SocketTimeoutException.class, extractor(player(ID, "UNPLAYABLE",
                "Bu video kullanılamıyor"))::fetchPage);
    }

    @Test
    void doesNotRetryOtherStatusesOrAnUnrelatedVideo() throws Exception {
        assertThrowsExactly(ContentNotAvailableException.class,
                extractor(player(ID, "ERROR", "This video is unavailable"))::fetchPage);
        assertThrowsExactly(ContentNotAvailableException.class,
                extractor(player("another-id0", "UNPLAYABLE", "Unavailable"))::fetchPage);
    }

    @Test
    void keepsOriginalFailureOnTimeout() throws Exception {
        final var error = assertThrowsExactly(SocketTimeoutException.class,
                extractor(UNPLAYABLE)::fetchPage);
        assertEquals(1, error.getSuppressed().length);
        assertInstanceOf(ContentNotAvailableException.class, error.getSuppressed()[0]);
        assertTrue(error.getSuppressed()[0].getMessage().contains("UNPLAYABLE"));
    }

    @Test
    void checksTheSecondPlayerResponse() throws Exception {
        assertThrowsExactly(PaidContentException.class,
                extractor(UNPLAYABLE, player(ID, "UNPLAYABLE", "Channel members only"))::fetchPage);
        assertThrowsExactly(ExtractionException.class,
                extractor(UNPLAYABLE, player("another-id0", "OK", ""))::fetchPage);
    }
}
