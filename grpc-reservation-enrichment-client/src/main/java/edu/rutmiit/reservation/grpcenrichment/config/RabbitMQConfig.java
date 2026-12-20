package edu.rutmiit.reservation.grpcenrichment.config;

import edu.rutmiit.reservation.events.RoutingKeys;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Конфигурация RabbitMQ для enrichment-клиента.
 *
 * Этот сервис делает две вещи:
 * 1. слушает только reservation.created, потому что обогащать нужно новую бронь;
 * 2. публикует reservation.enriched, чтобы audit-service увидел результат gRPC-аналитики.
 */
@Configuration
public class RabbitMQConfig {

    public static final String ENRICHMENT_QUEUE = "q.enrichment.reservation-created";
    public static final String ENRICHMENT_DLQ = "q.enrichment.reservation-created.dlq";

    // JSON-конвертер. Он превращает Java-объекты в JSON и JSON обратно в Java-объекты.

    @Bean
    public MessageConverter jsonMessageConverter(JsonMapper jsonMapper) {
        return new JacksonJsonMessageConverter(jsonMapper);
    }

    // RabbitTemplate нужен для отправки нового события reservation.enriched.

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        template.setObservationEnabled(true);
        template.addBeforePublishPostProcessors(message -> {
            String requestId = org.slf4j.MDC.get("requestId");
            if (requestId != null) message.getMessageProperties().setHeader("X-Request-ID", requestId);
            return message;
        });
        return template;
    }

    // Listener Container Factory настраивает потребителя сообщений из очереди.

    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            org.springframework.boot.amqp.autoconfigure.SimpleRabbitListenerContainerFactoryConfigurer configurer,
            MessageConverter jsonMessageConverter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setMessageConverter(jsonMessageConverter);
        factory.setConcurrentConsumers(1);
        factory.setMaxConcurrentConsumers(3);
        factory.setDefaultRequeueRejected(false);
        factory.setObservationEnabled(true);
        var advice = new java.util.ArrayList<org.aopalliance.aop.Advice>();
        if (factory.getAdviceChain() != null) advice.addAll(java.util.Arrays.asList(factory.getAdviceChain()));
        advice.add(new EventRequestIdAdvice());
        factory.setAdviceChain(advice.toArray(org.aopalliance.aop.Advice[]::new));
        return factory;
    }

    // Общий topic exchange для всех событий проекта.

    @Bean
    public TopicExchange eventsExchange() {
        return ExchangeBuilder
                .topicExchange(RoutingKeys.EXCHANGE)
                .durable(true)
                .build();
    }

    // Dead Letter Exchange для сообщений, которые не получилось обработать.

    @Bean
    public DirectExchange deadLetterExchange() {
        return ExchangeBuilder
                .directExchange(RoutingKeys.EXCHANGE + ".dlx")
                .durable(true)
                .build();
    }

    // Очередь, куда попадают только события создания брони.

    @Bean
    public Queue enrichmentQueue() {
        return QueueBuilder
                .durable(ENRICHMENT_QUEUE)
                .deadLetterExchange(RoutingKeys.EXCHANGE + ".dlx")
                .deadLetterRoutingKey(ENRICHMENT_DLQ)
                .build();
    }

    // Очередь для неудачных сообщений.

    @Bean
    public Queue enrichmentDlq() {
        return QueueBuilder.durable(ENRICHMENT_DLQ).build();
    }

    /**
     * Привязка: enrichment-клиент получает только reservation.created.
     * audit-service слушает все события через "#", а тут нужен только один тип.
     */
    @Bean
    public Binding enrichmentBinding(Queue enrichmentQueue, TopicExchange eventsExchange) {
        return BindingBuilder
                .bind(enrichmentQueue)
                .to(eventsExchange)
                .with(RoutingKeys.RESERVATION_CREATED);
    }

    @Bean
    public Binding enrichmentDlqBinding(Queue enrichmentDlq, DirectExchange deadLetterExchange) {
        return BindingBuilder
                .bind(enrichmentDlq)
                .to(deadLetterExchange)
                .with(ENRICHMENT_DLQ);
    }
}
