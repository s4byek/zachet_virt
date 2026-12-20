package edu.rutmiit.reservation.grpcenrichment.config;

import io.grpc.*;
import org.slf4j.MDC;

class RequestIdClientInterceptor implements ClientInterceptor {
    private static final Metadata.Key<String> REQUEST_ID = Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

    @Override
    public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(MethodDescriptor<ReqT, RespT> method,
                                                            CallOptions options, Channel next) {
        String requestId = MDC.get("requestId");
        return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, options)) {
            @Override
            public void start(Listener<RespT> listener, Metadata headers) {
                if (requestId != null) headers.put(REQUEST_ID, requestId);
                super.start(listener, headers);
            }
        };
    }
}
