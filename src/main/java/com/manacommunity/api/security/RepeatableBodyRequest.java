package com.manacommunity.api.security;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;

/** A request whose first bytes can be looked at in a filter and still read by the controller. */
class RepeatableBodyRequest extends HttpServletRequestWrapper {

    private final byte[] head;
    private final ServletInputStream stream;

    RepeatableBodyRequest(HttpServletRequest request, int peek) throws IOException {
        super(request);
        InputStream original = request.getInputStream();
        this.head = original.readNBytes(peek);
        InputStream all = new SequenceInputStream(new ByteArrayInputStream(head), original);
        this.stream = new ServletInputStream() {
            private boolean finished;

            @Override
            public int read() throws IOException {
                int b = all.read();
                finished = b < 0;
                return b;
            }

            @Override
            public int read(byte[] target, int offset, int length) throws IOException {
                int count = all.read(target, offset, length);
                finished = count < 0;
                return count;
            }

            @Override
            public boolean isFinished() {
                return finished;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                throw new UnsupportedOperationException();
            }
        };
    }

    byte[] head() {
        return head;
    }

    @Override
    public ServletInputStream getInputStream() {
        return stream;
    }

    @Override
    public BufferedReader getReader() {
        return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
}
