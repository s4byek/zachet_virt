package edu.rutmiit.reservation.grpcanalytics.config;

import io.grpc.*;
import io.opentelemetry.api.trace.Span;
import org.slf4j.MDC;

import java.util.List;

class RequestIdServerInterceptor implements ServerInterceptor {
    private static final Metadata.Key<String> REQUEST_ID = Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> call,
            Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        String header = headers.get(REQUEST_ID);
        String requestId = RequestIds.normalize(header == null ? List.of() : List.of(header));
        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(next.startCall(call, headers)) {
            private void correlated(Runnable action) {
                var previous = MDC.getCopyOfContextMap();
                MDC.put("requestId", requestId);
                var span = Span.current().getSpanContext();
                if (span.isValid()) {
                    MDC.put("traceId", span.getTraceId());
                    MDC.put("spanId", span.getSpanId());
                }
                try { action.run(); }
                finally {
                    if (previous == null) MDC.clear();
                    else MDC.setContextMap(previous);
                }
            }

            @Override public void onMessage(ReqT message) { correlated(() -> super.onMessage(message)); }
            @Override public void onHalfClose() { correlated(super::onHalfClose); }
            @Override public void onCancel() { correlated(super::onCancel); }
            @Override public void onComplete() { correlated(super::onComplete); }
            @Override public void onReady() { correlated(super::onReady); }
        };
    }
}
