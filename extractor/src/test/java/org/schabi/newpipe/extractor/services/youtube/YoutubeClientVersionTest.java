package org.schabi.newpipe.extractor.services.youtube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;

import java.io.IOException;
import java.util.List;

import javax.annotation.Nonnull;

class YoutubeClientVersionTest {
    private static final String VERSION = "2.20241212.01.00";
    private static final String HTML = """
            <script>var ytInitialData = {"responseContext":{"serviceTrackingParams":[\
            {"service":"CSI","params":[{"key":"cver","value":"%s"}]}]}};</script>
            """.formatted(VERSION);
    private String workerData;
    private String html = HTML;
    private int requests;

    @BeforeEach
    void setUp() {
        YoutubeParsingHelper.resetClientVersion();
        NewPipe.init(new Downloader() {
            @Override
            public Response execute(@Nonnull final Request request) throws IOException {
                requests++;
                final String body;
                if (request.url().endsWith("/sw.js_data")) {
                    body = workerData;
                } else if (request.url().contains("/results?")) {
                    body = html;
                } else {
                    throw new AssertionError(request.url());
                }
                if (body == null) {
                    throw new IOException("offline");
                }
                return new Response(200, "OK", null, body, request.url());
            }
        });
    }

    @AfterEach
    void reset() {
        YoutubeParsingHelper.resetClientVersion();
    }

    private static String data(final String value) {
        return "[[null,null,[[[" + "null,".repeat(16) + value + "]]]]]";
    }

    private static void checkHeaders() throws Exception {
        assertEquals(List.of(VERSION),
                YoutubeParsingHelper.getYouTubeHeaders().get("X-YouTube-Client-Version"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[[]]", "null", "42", "\"\"", "\"  \"", "\"en-GB\"", "\"2..4\""})
    void missingOrInvalidVersionUsesHtml(final String value) throws Exception {
        workerData = value.startsWith("[") ? value : data(value);
        checkHeaders();
        checkHeaders();
        assertEquals(2, requests);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.20261020.01.00-canary_experiment_2.20261019.01.00",
            "2.20261019.01.00-canary_control_2.20261020.01.00"})
    void keepsExperimentVersionsIntact(final String version) throws Exception {
        workerData = data("\"" + version + "\"");
        assertEquals(version, YoutubeParsingHelper.getClientVersion());
        assertEquals(1, requests);
    }

    @ParameterizedTest
    @ValueSource(strings = {VERSION, "2.20261019.01.00-canary_control_2.20261020.01.00"})
    void readsConfigEvenWithoutInitialData(final String version) throws Exception {
        workerData = "[[]]";
        html = "\"INNERTUBE_CONTEXT_CLIENT_VERSION\":\"" + version + "\"";
        assertEquals(version, YoutubeParsingHelper.getClientVersion());
        assertEquals(2, requests);
    }

    @Test
    void ignoresNonVersionTrackingValues() throws Exception {
        workerData = "[[]]";
        html = HTML.replace(VERSION, "en-GB")
                + "\"INNERTUBE_CONTEXT_CLIENT_VERSION\":\"" + VERSION + "\"";
        checkHeaders();
        assertEquals(2, requests);
    }

    @Test
    void failedFallbackDoesNotPoisonLaterRequests() throws Exception {
        workerData = "[[]]";
        html = null;
        assertThrows(IOException.class, YoutubeParsingHelper::getYouTubeHeaders);
        workerData = ")]}'" + data("\"" + VERSION + "\"");
        checkHeaders();
        assertEquals(3, requests);
    }

    @Test
    void canUseSecondTrackingServiceWhenFirstIsMissing() throws Exception {
        workerData = "[[]]";
        html = HTML.replace("CSI", "ECATCHER").replace("cver", "client.version");
        checkHeaders();
        assertEquals(2, requests);
    }
}
