package com.lemon.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.lemon.biz.notify.FeishuNotifier;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

class GlobalExceptionHandlerTest {

    private final FeishuNotifier notifier = mock(FeishuNotifier.class);
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(notifier);
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/app/recite/books/1/items");

    @Test
    void clientDisconnect_noAlertNoBody() {
        IOException io = new IOException("Broken pipe");
        AsyncRequestNotUsableException anu = new AsyncRequestNotUsableException("ServletOutputStream failed to write: " + io, io);
        Exception e = new HttpMessageNotWritableException("Could not write JSON: " + anu.getMessage(), anu);

        assertThat(handler.handleOther(e, request)).isNull();
        verify(notifier, never()).sendThrottled(anyString(), any(), any(), anyString(), anyString());
    }

    @Test
    void realError_alertsAndReturnsServerError() {
        Exception e = new HttpMessageNotWritableException("Could not write JSON", new NullPointerException("x"));

        R<Void> r = handler.handleOther(e, request);
        assertThat(r.getCode()).isEqualTo(ErrorCode.SERVER_ERROR.getCode());
        verify(notifier).sendThrottled(anyString(), any(), any(), anyString(), anyString());
    }
}
