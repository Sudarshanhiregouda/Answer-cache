package io.answercache.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.unit.DataSize;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestSizeFilterTest {
    private final RequestSizeFilter filter = new RequestSizeFilter(new ObjectMapper(), DataSize.ofBytes(100));

    /** A request whose length is not declared up front, like a chunked upload. */
    private static MockHttpServletRequest chunked(int bytes) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/x") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent(new byte[bytes]);
        return request;
    }

    @Test
    void declaredLengthOverTheCapIsAnswered413WithoutReading() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/x");
        request.setContent(new byte[101]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            throw new AssertionError("chain must not run");
        });
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("100 bytes");
    }

    @Test
    void undeclaredLengthIsCountedWhileReading() {
        assertThatThrownBy(() -> filter.doFilter(chunked(101), new MockHttpServletResponse(),
                (req, res) -> req.getInputStream().readAllBytes()))
                .isInstanceOf(RequestTooLargeException.class);
    }

    @Test
    void bodyAtTheCapPasses() throws Exception {
        filter.doFilter(chunked(100), new MockHttpServletResponse(), (req, res) -> {
            try {
                assertThat(req.getInputStream().readAllBytes()).hasSize(100);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
    }
}
