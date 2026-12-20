package edu.rutmiit.reservation.notificationservice.config;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;

import java.util.List;

class EventRequestIdAdvice implements MethodInterceptor {
    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        String previous = MDC.get("requestId");
        String requestId = null;
        for (Object argument : invocation.getArguments()) {
            if (argument instanceof Message message) {
                Object header = message.getMessageProperties().getHeader("X-Request-ID");
                requestId = RequestIds.normalize(header instanceof String value ? List.of(value) : List.of());
            }
        }
        if (requestId == null) MDC.remove("requestId");
        else MDC.put("requestId", requestId);
        try {
            return invocation.proceed();
        } finally {
            if (previous == null) MDC.remove("requestId");
            else MDC.put("requestId", previous);
        }
    }
}
