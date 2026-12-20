package edu.rutmiit.reservation.service.config;

import edu.rutmiit.reservation.events.RoutingKeys;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;


@Configuration
public class RabbitMQConfig {

    @Bean
    public MessageConverter jsonMessageConverter(JsonMapper jsonMapper) {
        return new JacksonJsonMessageConverter(jsonMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        template.setMandatory(true);
        template.setObservationEnabled(true);
        template.addBeforePublishPostProcessors(message -> {
            String requestId = org.slf4j.MDC.get("requestId");
            if (requestId != null) message.getMessageProperties().setHeader("X-Request-ID", requestId);
            return message;
        });
        return template;
    }

    @Bean
    public TopicExchange eventsExchange() {
        return ExchangeBuilder
                .topicExchange(RoutingKeys.EXCHANGE)
                .durable(true)
                .build();
    }

    @Bean
    public Declarables auditRoute(TopicExchange eventsExchange) {
        DirectExchange dlx = ExchangeBuilder.directExchange(RoutingKeys.AUDIT_DLX).durable(true).build();
        var audit = QueueBuilder.durable(RoutingKeys.AUDIT_QUEUE)
                .deadLetterExchange(RoutingKeys.AUDIT_DLX).deadLetterRoutingKey(RoutingKeys.AUDIT_DLQ).build();
        var dead = QueueBuilder.durable(RoutingKeys.AUDIT_DLQ).build();
        return new Declarables(dlx, audit, dead,
                BindingBuilder.bind(audit).to(eventsExchange).with(RoutingKeys.ALL_EVENTS),
                BindingBuilder.bind(dead).to(dlx).with(RoutingKeys.AUDIT_DLQ));
    }
}
