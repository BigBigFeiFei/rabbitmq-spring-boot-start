package com.zlf.starter;

import cn.hutool.core.collection.CollectionUtil;
import com.alibaba.fastjson.JSON;
import com.zlf.config.RabbitConfig;
import com.zlf.config.RabbitProperties;
import com.zlf.config.RabbitProperties.Cache;
import com.zlf.config.RabbitProperties.Cache.Connection;
import com.zlf.config.RabbitProperties.ContainerType;
import com.zlf.config.RabbitProperties.DirectContainer;
import com.zlf.config.RabbitProperties.ListenerRetry;
import com.zlf.config.RabbitProperties.Retry;
import com.zlf.config.RabbitProperties.SimpleContainer;
import com.zlf.config.RabbitProperties.Template;
import com.zlf.constants.ErrorExchangeQueueInfo;
import com.zlf.dto.EqbBeanInfo;
import com.zlf.dto.ExchangeQueueDto;
import com.zlf.enums.DelayTypeEnum;
import com.zlf.enums.ExchangeTypeEnum;
import com.zlf.enums.FunctionTypeEnum;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.CustomExchange;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.HeadersExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.DirectRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.config.StatefulRetryOperationsInterceptorFactoryBean;
import org.springframework.amqp.rabbit.config.StatelessRetryOperationsInterceptorFactoryBean;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory.ConfirmType;
import org.springframework.amqp.rabbit.connection.RabbitConnectionFactoryBean;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.ImmediateRequeueMessageRecoverer;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.amqp.rabbit.retry.RepublishMessageRecoverer;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.PropertyMapper;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.interceptor.MethodArgumentsKeyGenerator;
import org.springframework.retry.interceptor.NewMethodArgumentsIdentifier;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.util.CollectionUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * spring:
 * rabbitmq:
 * listener:
 * simple:
 * acknowledge-mode: auto #由spring监测listener代码是否出现异常，没有异常则返回ack；抛出异常则返回nack
 * manual：手动ack，需要在业务代码结束后，调用api发送ack。
 * auto：自动ack，由spring监测listener代码是否出现异常，没有异常则返回ack；抛出异常则返回nack
 * none：关闭ack，MQ假定消费者获取消息后会成功处理，因此消息投递后立即被删除(此时，消息投递是不可靠的，可能丢失)
 * <p>
 * 原文链接：https://blog.csdn.net/m0_53142956/article/details/127792054
 *
 * @author zlf
 */
@Data
@Slf4j
public class ZlfRabbitMqRegistrar implements
        ImportBeanDefinitionRegistrar,
        InitializingBean,
        EnvironmentAware,
        ApplicationContextAware {

    /**
     * 容器上下文
     */
    private ApplicationContext applicationContext;

    /**
     * 连接工厂beanNames
     */
    private ConcurrentHashMap<Integer, String> ccfMaps = new ConcurrentHashMap<>();

    /**
     * 监听工厂beanNames
     */
    private ConcurrentHashMap<Integer, String> lsMaps;

    /**
     * 配置信息
     */
    private RabbitConfig rabbitConfig;

    /**
     * 本类的beanName
     */
    private String zrBeanName = ZlfRabbitMqRegistrar.class.getSimpleName();

    /**
     * 配置注册bean定义
     *
     * @param importingClassMetadata
     * @param registry
     */
    @Override
    public void registerBeanDefinitions(AnnotationMetadata importingClassMetadata, BeanDefinitionRegistry registry) {
        List<RabbitProperties> rps = rabbitConfig.getRps();
        if (CollectionUtils.isEmpty(rps)) {
            throw new RuntimeException("rabbitMq的rps配置不为空,请检查配置!");
        }
        ConcurrentHashMap<Integer, String> lsMap = new ConcurrentHashMap<>();
        if (!registry.containsBeanDefinition(zrBeanName)) {
            BeanDefinitionBuilder zrBeanNameBeanBdBuilder = BeanDefinitionBuilder
                    .genericBeanDefinition(ZlfRabbitMqRegistrar.class);
            zrBeanNameBeanBdBuilder.addPropertyValue("lsMaps", lsMap);
            registry.registerBeanDefinition(zrBeanName, zrBeanNameBeanBdBuilder.getBeanDefinition());
        }
        log.info("zlf.postProcessBeanDefinitionRegistry:rps.size:{},rps:{}", rps.size(), JSON.toJSONString(rps));
        for (int i = 0; i < rps.size(); i++) {
            List<EqbBeanInfo> eqbBeanInfos = new ArrayList<>();
            RabbitProperties rabbitProperties = rps.get(i);
            this.checkRabbitProperties(rabbitProperties);
            this.registerExchangeQueue(registry, rabbitProperties, i, eqbBeanInfos);
            this.registerDefaultExchangeQueue(registry, rabbitProperties, i, eqbBeanInfos);
            if (rabbitProperties.getHasErrorExchangeQueue()) {
                this.registerErrorExchangeQueue(registry, i, eqbBeanInfos);
            }
            //构建生产者的连接工厂bean定义注册
            try {
                this.registerCachingConnectionFactory(registry, rps.get(i), i);
            } catch (Exception e) {
                throw new RuntimeException("zlf.registerBeanDefinitions.bean定义异常");
            }
            //构建RabbitTemplate和RabbitAdmin的bean定义注册
            this.registerRabbitTemplateAndRabbitAdmin(registry, rps.get(i), i, eqbBeanInfos);
            //构建消费者的连接工厂bean定义注册
            this.registerRabbitListenerContainerFactory(registry, rps.get(i), i, lsMap);
        }
    }


    /**
     * 注册消息转换器bean定义
     */
    private void registerJackson2JsonMessageConverter(BeanDefinitionRegistry beanDefinitionRegistry, String messageConverterBeanName) {
        if (!beanDefinitionRegistry.containsBeanDefinition(messageConverterBeanName)) {
            BeanDefinitionBuilder j2jBdBuilder = BeanDefinitionBuilder
                    .genericBeanDefinition(Jackson2JsonMessageConverter.class);
            beanDefinitionRegistry.registerBeanDefinition(messageConverterBeanName, j2jBdBuilder.getBeanDefinition());
        }
    }


    /**
     * 缓存链接工厂bean定义
     */
    private void registerCachingConnectionFactory(BeanDefinitionRegistry beanDefinitionRegistry, RabbitProperties rabbitProperties, Integer i) throws Exception {
        String cachingConnectionFactoryBeanName = CachingConnectionFactory.class.getName() + i;
        if (!beanDefinitionRegistry.containsBeanDefinition(cachingConnectionFactoryBeanName)) {
            BeanDefinitionBuilder ccfBdBuilder = BeanDefinitionBuilder
                    .genericBeanDefinition(CachingConnectionFactory.class)
                    .addConstructorArgValue(getRabbitConnectionFactoryBean(rabbitProperties).getObject())
                    .addPropertyValue("addresses", rabbitProperties.determineAddresses())
                    .addPropertyValue("publisherReturns", rabbitProperties.getPublisherReturns())
                    .addPropertyValue("publisherConfirmType", rabbitProperties.getPublisherConfirmType());
            Cache.Channel channel = rabbitProperties.getCache().getChannel();
            if (Objects.nonNull(channel.getSize())) {
                ccfBdBuilder.addPropertyValue("channelCacheSize", channel.getSize());
            }
            if (Objects.nonNull(channel.getCheckoutTimeout())) {
                ccfBdBuilder.addPropertyValue("channelCheckoutTimeout", channel.getCheckoutTimeout().toMillis());
            }
            Connection connection = rabbitProperties.getCache().getConnection();
            if (Objects.nonNull(connection.getMode())) {
                ccfBdBuilder.addPropertyValue("cacheMode", connection.getMode());
            }
            if (Objects.nonNull(connection.getSize())) {
                ccfBdBuilder.addPropertyValue("connectionCacheSize", connection.getSize());
            }
            // 注册cachingConnectionFactory的bean
            beanDefinitionRegistry.registerBeanDefinition(cachingConnectionFactoryBeanName, ccfBdBuilder.getBeanDefinition());
            log.info("zlf.ConfigurableBeanFactory注册完成,beanName:{}", cachingConnectionFactoryBeanName);
            ccfMaps.put(i, cachingConnectionFactoryBeanName);
        }
    }

    /**
     * 注册监听工厂
     *
     * @param beanDefinitionRegistry
     * @param rabbitProperties
     * @param i
     * @param lsMap
     */
    private void registerRabbitListenerContainerFactory(BeanDefinitionRegistry beanDefinitionRegistry, RabbitProperties rabbitProperties, Integer i, ConcurrentHashMap<Integer, String> lsMap) {
        //构建监听工厂实例并注入
        RabbitProperties.Listener listener = rabbitProperties.getListener();
        ContainerType type = listener.getType();
        RabbitProperties.AmqpContainer amqpContainer = null;
        BeanDefinitionBuilder rlcfBdBuilder = null;
        if (ContainerType.SIMPLE.equals(type)) {
            rlcfBdBuilder = BeanDefinitionBuilder
                    .genericBeanDefinition(SimpleRabbitListenerContainerFactory.class);
            amqpContainer = listener.getSimple();
        } else if (ContainerType.DIRECT.equals(type)) {
            rlcfBdBuilder = BeanDefinitionBuilder
                    .genericBeanDefinition(DirectRabbitListenerContainerFactory.class);
            amqpContainer = listener.getDirect();
        }
        if (Objects.nonNull(rlcfBdBuilder)) {
            rlcfBdBuilder.addPropertyReference("connectionFactory", ccfMaps.get(i));
            rlcfBdBuilder.addPropertyValue("autoStartup", amqpContainer.isAutoStartup());
            if (StringUtils.isNotEmpty(rabbitProperties.getMessageConverterBeanName())) {
                rlcfBdBuilder.addPropertyReference("messageConverter", rabbitProperties.getMessageConverterBeanName());
            } else {
                String messageConverterBeanName = "messageConverter" + i;
                rlcfBdBuilder.addPropertyReference("messageConverter", messageConverterBeanName);
            }
            if (Objects.nonNull(amqpContainer.getAcknowledgeMode())) {
                rlcfBdBuilder.addPropertyValue("acknowledgeMode", amqpContainer.getAcknowledgeMode());
            }
            if (Objects.nonNull(amqpContainer.getPrefetch())) {
                rlcfBdBuilder.addPropertyValue("prefetchCount", amqpContainer.getPrefetch());
            }
            if (Objects.nonNull(amqpContainer.getDefaultRequeueRejected())) {
                rlcfBdBuilder.addPropertyValue("defaultRequeueRejected", amqpContainer.getDefaultRequeueRejected());
            }
            if (Objects.nonNull(amqpContainer.getIdleEventInterval())) {
                rlcfBdBuilder.addPropertyValue("idleEventInterval", amqpContainer.getIdleEventInterval().toMillis());
            }
            rlcfBdBuilder.addPropertyValue("missingQueuesFatal", amqpContainer.isMissingQueuesFatal());
            ListenerRetry retry2 = amqpContainer.getRetry();
            if (retry2.isEnabled()) {
                String srpBeanName = "listenerSimpleRetryPolicy" + i;
                String ebopBeanName = "listenerBackOffPolicy" + i;
                String rtBeanName = "listenerRetryTemplate" + i;
                this.registerTemplateRetryTemplate(
                        beanDefinitionRegistry,
                        srpBeanName,
                        ebopBeanName,
                        rtBeanName,
                        retry2.getMaxAttempts(),
                        retry2.getMultiplier(),
                        retry2.getMaxInterval());
                /**
                 * 在开启重试模式后，重试次数耗尽，如果消息依然失败，则需要有MessageRecovery接口来处理，它包含三种不同的实现：
                 *
                 * RejectAndDontRequeueRecoverer：重试耗尽后，直接reject，【丢弃消息】【默认】就是这种方式
                 * ImmediateRequeueMessageRecoverer：重试耗尽后，返回nack，消息重新入队（Immediate立刻重入队）（但是频率比没有配置消费失败重载机制低一些）
                 * RepublishMessageRecoverer（推荐）：重试耗尽后，将失败消息投递到指定的交换机
                 */
                //消息接受拒绝后发送到异常队列(默认丢弃)
                String msgRCoverBeanName = "messageRecoverer" + i;
                if (!beanDefinitionRegistry.containsBeanDefinition(msgRCoverBeanName)) {
                    String messageRecovererClassName = rabbitProperties.getMessageRecovererClassName();
                    BeanDefinitionBuilder msgRcoverBdb = null;
                    if (Objects.equals(messageRecovererClassName, "RepublishMessageRecoverer")) {
                        Boolean hasErrorExchangeQueue = rabbitProperties.getHasErrorExchangeQueue();
                        String exchangeName = null;
                        String routingKey = null;
                        if (hasErrorExchangeQueue) {
                            exchangeName = ErrorExchangeQueueInfo.ERROR_EXCHANGE_PREFIX + i;
                            routingKey = ErrorExchangeQueueInfo.ERROR_KEY_PREFIX + i;
                        } else {
                            Template template = rabbitProperties.getTemplate();
                            if (Objects.nonNull(template)) {
                                exchangeName = template.getExchange();
                                routingKey = template.getRoutingKey();
                            }
                        }
                        if (StringUtils.isNotEmpty(exchangeName) && StringUtils.isNotEmpty(routingKey)) {
                            msgRcoverBdb = BeanDefinitionBuilder.genericBeanDefinition(RepublishMessageRecoverer.class);
                            msgRcoverBdb.addConstructorArgReference(RabbitTemplate.class.getName() + i);
                            msgRcoverBdb.addConstructorArgValue(exchangeName);
                            msgRcoverBdb.addConstructorArgValue(routingKey);
                        }
                    } else if (Objects.equals(messageRecovererClassName, "ImmediateRequeueMessageRecoverer")) {
                        msgRcoverBdb = BeanDefinitionBuilder.genericBeanDefinition(ImmediateRequeueMessageRecoverer.class);
                    } else {
                        msgRcoverBdb = BeanDefinitionBuilder.genericBeanDefinition(RejectAndDontRequeueRecoverer.class);
                    }
                    if (Objects.nonNull(msgRcoverBdb)) {
                        beanDefinitionRegistry.registerBeanDefinition(msgRCoverBeanName, msgRcoverBdb.getBeanDefinition());
                    }
                }
                String riBeanName = "ri" + i;
                if (!beanDefinitionRegistry.containsBeanDefinition(riBeanName)) {
                    BeanDefinitionBuilder riBdb = null;
                    if (retry2.isStateless()) {
                        riBdb = BeanDefinitionBuilder.genericBeanDefinition(StatelessRetryOperationsInterceptorFactoryBean.class);
                        riBdb.addPropertyReference("retryTemplate", rtBeanName);
                        riBdb.addPropertyReference("messageRecoverer", msgRCoverBeanName);
                    } else {
                        riBdb = BeanDefinitionBuilder.genericBeanDefinition(StatefulRetryOperationsInterceptorFactoryBean.class);
                        riBdb.addPropertyReference("retryTemplate", rtBeanName);
                        riBdb.addPropertyReference("messageRecoverer", msgRCoverBeanName);
                        String naicBeanName = "newMessageIdentifier" + i;
                        if (!beanDefinitionRegistry.containsBeanDefinition(naicBeanName)) {
                            BeanDefinitionBuilder naicBdb = BeanDefinitionBuilder.genericBeanDefinition(NewMethodArgumentsIdentifierClass.class);
                            beanDefinitionRegistry.registerBeanDefinition(naicBeanName, naicBdb.getBeanDefinition());
                            riBdb.addPropertyReference("newMessageIdentifier", naicBeanName);
                        }
                        String makgcBeanName = "messageKeyGenerator" + i;
                        if (!beanDefinitionRegistry.containsBeanDefinition(makgcBeanName)) {
                            BeanDefinitionBuilder makgcBdb = BeanDefinitionBuilder.genericBeanDefinition(MethodArgumentsKeyGeneratorClass.class);
                            beanDefinitionRegistry.registerBeanDefinition(makgcBeanName, makgcBdb.getBeanDefinition());
                            riBdb.addPropertyReference("messageKeyGenerator", makgcBeanName);
                        }
                    }
                    if (Objects.nonNull(riBdb)) {
                        beanDefinitionRegistry.registerBeanDefinition(riBeanName, riBdb.getBeanDefinition());
                    }
                }

                rlcfBdBuilder.addPropertyReference("adviceChain", riBeanName);
            }

            if (ContainerType.SIMPLE.equals(type)) {
                SimpleContainer simple = listener.getSimple();
                if (Objects.nonNull(simple.getConcurrency())) {
                    rlcfBdBuilder.addPropertyValue("concurrentConsumers", simple.getConcurrency());
                }
                if (Objects.nonNull(simple.getMaxConcurrency())) {
                    rlcfBdBuilder.addPropertyValue("maxConcurrentConsumers", simple.getMaxConcurrency());
                }
                if (Objects.nonNull(simple.getBatchSize())) {
                    rlcfBdBuilder.addPropertyValue("batchSize", simple.getBatchSize());
                }
                String rabbitListenerContainerFactoryBeanName = SimpleRabbitListenerContainerFactory.class.getName() + i;
                if (!beanDefinitionRegistry.containsBeanDefinition(rabbitListenerContainerFactoryBeanName)) {
                    beanDefinitionRegistry.registerBeanDefinition(rabbitListenerContainerFactoryBeanName, rlcfBdBuilder.getBeanDefinition());
                    log.info("zlf.SimpleRabbitListenerContainerFactory注册完成,beanName:{}", SimpleRabbitListenerContainerFactory.class.getName() + i);
                }
                lsMap.put(i, rabbitListenerContainerFactoryBeanName);
            } else if (ContainerType.DIRECT.equals(type)) {
                DirectContainer direct = listener.getDirect();
                if (Objects.nonNull(direct.getConsumersPerQueue())) {
                    rlcfBdBuilder.addPropertyValue("consumersPerQueue", direct.getConsumersPerQueue());
                }
                String rabbitListenerContainerFactoryBeanName = DirectRabbitListenerContainerFactory.class.getName() + i;
                if (!beanDefinitionRegistry.containsBeanDefinition(rabbitListenerContainerFactoryBeanName)) {
                    beanDefinitionRegistry.registerBeanDefinition(rabbitListenerContainerFactoryBeanName, rlcfBdBuilder.getBeanDefinition());
                    log.info("zlf.DirectRabbitListenerContainerFactory注册完成,beanName:{}", DirectRabbitListenerContainerFactory.class.getName() + i);
                }
                lsMap.put(i, rabbitListenerContainerFactoryBeanName);
            }
        }
    }

    public class NewMethodArgumentsIdentifierClass implements NewMethodArgumentsIdentifier {

        @Override
        public boolean isNew(Object[] args) {
            Message message = argToMessage(args);
            if (Objects.nonNull(message)) {
                return !message.getMessageProperties().isRedelivered();
            }
            return false;
        }
    }

    public class MethodArgumentsKeyGeneratorClass implements MethodArgumentsKeyGenerator {

        @Override
        public Object getKey(Object[] item) {
            Message message = argToMessage(item);
            if (Objects.nonNull(message)) {
                String messageId = message.getMessageProperties().getMessageId();
                if (messageId == null && message.getMessageProperties().isRedelivered()) {
                    message.getMessageProperties().setFinalRetryForMessageWithNoId(true);
                }
                return messageId;
            }
            return UUID.randomUUID();
        }
    }

    private Message argToMessage(Object[] args) {
        Object arg = args[1];
        Message message = null;
        if (arg instanceof Message) {
            message = (Message) arg;
        } else if (arg instanceof List) {
            message = ((List<Message>) arg).get(0);
        }
        return message;
    }

    /**
     * rabbitTemplate的bean定义
     */
    private void registerRabbitTemplateAndRabbitAdmin(BeanDefinitionRegistry beanDefinitionRegistry, RabbitProperties rabbitProperties, Integer i, List<EqbBeanInfo> eqbBeanInfos) {
        String index = "" + i;
        BeanDefinitionBuilder rtBdBuilder = BeanDefinitionBuilder
                .genericBeanDefinition(RabbitTemplate.class)
                .addConstructorArgReference(ccfMaps.get(i));
        String rabbitTemplateBeanName = this.getRabbitTemplateBeanName(beanDefinitionRegistry, rtBdBuilder, rabbitProperties, index, rabbitProperties.getConfirmCallbackBeanName(), rabbitProperties.getReturnCallbackBeanName());
        // 注册RabbitAdmin的bean定义
        BeanDefinitionBuilder adBdBuilder = BeanDefinitionBuilder
                .genericBeanDefinition(RabbitAdmin.class)
                .addConstructorArgReference(rabbitTemplateBeanName)
                .addPropertyValue("eqbBeanInfos", eqbBeanInfos);
        String rabbitAdminBeanName = RabbitAdmin.class.getName() + "_" + i;
        if (!beanDefinitionRegistry.containsBeanDefinition(rabbitAdminBeanName)) {
            beanDefinitionRegistry.registerBeanDefinition(rabbitAdminBeanName, adBdBuilder.getBeanDefinition());
            log.info("zlf.RabbitAdmin注册完成,beanName:{}", rabbitAdminBeanName);
        }
    }

    /**
     * RabbitTemplate的bean属性设置及获取beanName
     *
     * @param rtBdBuilder
     * @param rabbitProperties
     * @param index
     * @param confirmCallbackBeanName
     * @param returnCallbackBeanName
     * @return
     */
    private String getRabbitTemplateBeanName(BeanDefinitionRegistry beanDefinitionRegistry,
                                             BeanDefinitionBuilder rtBdBuilder,
                                             RabbitProperties rabbitProperties,
                                             String index,
                                             String confirmCallbackBeanName,
                                             String returnCallbackBeanName) {
        if (StringUtils.isNotEmpty(rabbitProperties.getMessageConverterBeanName())) {
            rtBdBuilder.addPropertyReference("messageConverter", rabbitProperties.getMessageConverterBeanName());
        } else {
            String messageConverterBeanName = "messageConverter" + index;
            this.registerJackson2JsonMessageConverter(beanDefinitionRegistry, messageConverterBeanName);
            rtBdBuilder.addPropertyReference("messageConverter", messageConverterBeanName);
        }
        Template template = rabbitProperties.getTemplate();
        ConfirmType publisherConfirmType = rabbitProperties.getPublisherConfirmType();
        log.info("第{}个配置的publisherConfirmType:{}", index, JSON.toJSONString(publisherConfirmType));
        //生产者confirm
        /**
         * publish-confirm-type：开启publisher-confirm，这里支持两种类型：
         * simple：【同步】等待confirm结果，直到超时（可能引起代码阻塞）
         * correlated：【异步】回调，定义ConfirmCallback，MQ返回结果时会回调这个ConfirmCallback
         * publish-returns：开启publish-return功能，同样是基于callback机制，不过是定义ReturnCallback
         * template.mandatory：
         * 定义当消息从交换机路由到队列失败时的策略。
         * 【true，则调用ReturnCallback；false：则直接丢弃消息】
         */
        if (ConfirmType.CORRELATED.equals(publisherConfirmType)) {
            if (StringUtils.isNotEmpty(confirmCallbackBeanName)) {
                rtBdBuilder.addPropertyReference("confirmCallback", confirmCallbackBeanName);
            }
        }
        Boolean publisherReturns = rabbitProperties.getPublisherReturns();
        Boolean mandatory = template.getMandatory();
        log.info("第{}个配置的publisherReturns:{},mandatory:{}", index, publisherReturns, mandatory);
        //消息回调
        //开启强制回调
        if (mandatory && publisherReturns) {
            rtBdBuilder.addPropertyValue("mandatory", template.getMandatory());
            if (StringUtils.isNotEmpty(returnCallbackBeanName)) {
                //设置消息回调
                rtBdBuilder.addPropertyReference("returnCallback", returnCallbackBeanName);
            }
        }
        Retry retry = rabbitProperties.getTemplate().getRetry();
        if (retry.isEnabled()) {
            String srpBeanName = "tmpSimpleRetryPolicy" + index;
            String ebopBeanName = "tmpBackOffPolicy" + index;
            String rtBeanName = "tmpRetryTemplate" + index;
            this.registerTemplateRetryTemplate(
                    beanDefinitionRegistry,
                    srpBeanName,
                    ebopBeanName,
                    rtBeanName,
                    retry.getMaxAttempts(),
                    retry.getMultiplier(),
                    retry.getMaxInterval());
            rtBdBuilder.addPropertyReference("retryTemplate", rtBeanName);
        }
        Duration receiveTimeout = template.getReceiveTimeout();
        if (Objects.nonNull(receiveTimeout)) {
            rtBdBuilder.addPropertyValue("receiveTimeout", receiveTimeout.toMillis());
        }
        Duration replyTimeout = template.getReplyTimeout();
        if (Objects.nonNull(replyTimeout)) {
            rtBdBuilder.addPropertyValue("replyTimeout", replyTimeout.toMillis());
        }
        /**
         * 这个template的交换机、路由键、默认队列--在开启了重试,当达到重试次数之后,消息将会发送到一个备份交换机和队列
         * 防止消息投递丢失
         */
        String exchange = template.getExchange();
        if (StringUtils.isNotBlank(exchange)) {
            rtBdBuilder.addPropertyValue("exchange", exchange);
        }
        String routingKey = template.getRoutingKey();
        if (StringUtils.isNotBlank(routingKey)) {
            rtBdBuilder.addPropertyValue("routingKey", routingKey);
        }
        String defaultReceiveQueue = template.getDefaultReceiveQueue();
        if (StringUtils.isNotBlank(defaultReceiveQueue)) {
            rtBdBuilder.addPropertyValue("defaultReceiveQueue", defaultReceiveQueue);
        }
        String rabbitTemplateBeanName = RabbitTemplate.class.getName() + index;
        if (!beanDefinitionRegistry.containsBeanDefinition(rabbitTemplateBeanName)) {
            beanDefinitionRegistry.registerBeanDefinition(rabbitTemplateBeanName, rtBdBuilder.getBeanDefinition());
            log.info("zlf.RabbitTemplate注册完成,beanName:{}", rabbitTemplateBeanName);
        }
        return rabbitTemplateBeanName;
    }

    /**
     * 注册的RetryTemplate的bean定义
     *
     * @param beanDefinitionRegistry
     * @param srpBeanName
     * @param ebopBeanName
     * @param rtBeanName
     * @param maxAttempts
     * @param multiplier
     * @param maxInterval
     */
    private void registerTemplateRetryTemplate(BeanDefinitionRegistry beanDefinitionRegistry,
                                               String srpBeanName,
                                               String ebopBeanName,
                                               String rtBeanName,
                                               int maxAttempts,
                                               double multiplier,
                                               Duration maxInterval) {
        if (!beanDefinitionRegistry.containsBeanDefinition(srpBeanName)) {
            BeanDefinitionBuilder tmpBdb = BeanDefinitionBuilder.genericBeanDefinition(SimpleRetryPolicy.class)
                    .addPropertyValue("maxAttempts", maxAttempts);
            beanDefinitionRegistry.registerBeanDefinition(srpBeanName, tmpBdb.getBeanDefinition());
        }
        if (!beanDefinitionRegistry.containsBeanDefinition(ebopBeanName)) {
            BeanDefinitionBuilder ebopBdb = BeanDefinitionBuilder.genericBeanDefinition(ExponentialBackOffPolicy.class);
            ebopBdb.addPropertyValue("multiplier", multiplier);
            if (Objects.nonNull(maxInterval)) {
                ebopBdb.addPropertyValue("maxInterval", maxInterval.toMillis());
            }
            beanDefinitionRegistry.registerBeanDefinition(ebopBeanName, ebopBdb.getBeanDefinition());
        }
        if (!beanDefinitionRegistry.containsBeanDefinition(rtBeanName)) {
            BeanDefinitionBuilder rtBdb = BeanDefinitionBuilder.genericBeanDefinition(RetryTemplate.class);
            rtBdb.addPropertyReference("retryPolicy", srpBeanName);
            rtBdb.addPropertyReference("backOffPolicy", ebopBeanName);
            beanDefinitionRegistry.registerBeanDefinition(rtBeanName, rtBdb.getBeanDefinition());
        }
    }

    /**
     * 检查rabbitProperties配置的主要参数
     *
     * @param rabbitProperties
     */
    private void checkRabbitProperties(RabbitProperties rabbitProperties) {
        String virtualHost = rabbitProperties.getVirtualHost();
        if (StringUtils.isEmpty(virtualHost)) {
            throw new RuntimeException("RabbitProperties.virtualHost不为空");
        }
        String addresses = rabbitProperties.getAddresses();
        if (StringUtils.isEmpty(addresses)) {
            throw new RuntimeException("RabbitProperties.addresses不为空");
        }
        Integer port = rabbitProperties.getPort();
        if (Objects.isNull(port)) {
            throw new RuntimeException("RabbitProperties.port不为空");
        }
        String username = rabbitProperties.getUsername();
        if (StringUtils.isEmpty(username)) {
            throw new RuntimeException("RabbitProperties.username不为空");
        }
        String password = rabbitProperties.getPassword();
        if (StringUtils.isEmpty(password)) {
            throw new RuntimeException("RabbitProperties.password不为空");
        }
    }

    /**
     * 注册交换机、对列及绑定关系
     *
     * @param rabbitProperties
     * @param i
     */
    private void registerExchangeQueue(BeanDefinitionRegistry beanDefinitionRegistry, RabbitProperties rabbitProperties, Integer i, List<EqbBeanInfo> eqbBeanInfos) {
        List<ExchangeQueueDto> eqs = rabbitProperties.getEqs();
        if (CollectionUtil.isNotEmpty(eqs)) {
            for (int j = 0; j < eqs.size(); j++) {
                String bindingIndex = "" + i + j;
                log.info("zlf.bindingIndex:{}", bindingIndex);
                ExchangeQueueDto exchangeQueueDto = eqs.get(j);
                log.info("zlf.exchangeQueueDto:{}", JSON.toJSONString(exchangeQueueDto));
                String functionType = exchangeQueueDto.getFunctionType();
                log.info("zlf.functionType:{}", functionType);
                if (FunctionTypeEnum.NORMAL.getFunctionType().equals(functionType)) {
                    this.createRelationship(beanDefinitionRegistry, FunctionTypeEnum.NORMAL, exchangeQueueDto, bindingIndex, false, eqbBeanInfos);
                } else if (FunctionTypeEnum.DELAY.getFunctionType().equals(functionType)) {
                    Integer delayType = exchangeQueueDto.getDelayType();
                    log.info("zlf.delayType:{}", delayType);
                    if (DelayTypeEnum.ONE.getDelayType().equals(delayType)) {
                        //延迟插件实现延迟队列
                        String exchangeType = exchangeQueueDto.getExchangeType();
                        if (!ExchangeTypeEnum.CUSTOM.getExchangeType().equals(exchangeType)) {
                            throw new RuntimeException("延迟插件实现延迟队列交换机类型exchangeType必须定义为:custom");
                        }
                        this.createRelationship(beanDefinitionRegistry, FunctionTypeEnum.DELAY, exchangeQueueDto, bindingIndex, false, eqbBeanInfos);
                    } else if (DelayTypeEnum.TWO.getDelayType().equals(delayType)) {
                        //TTL + 死信队列实现延迟队列
                        this.createRelationship(beanDefinitionRegistry, FunctionTypeEnum.DELAY, exchangeQueueDto, bindingIndex, false, eqbBeanInfos);
                    } else if (DelayTypeEnum.THREE.getDelayType().equals(delayType)) {
                        //延迟交换机 + 消息设置setHeader("x-delay", xxx)
                        this.createRelationship(beanDefinitionRegistry, FunctionTypeEnum.DELAY, exchangeQueueDto, bindingIndex, true, eqbBeanInfos);
                    }
                }
            }
        }
    }

    /**
     * 创建关系
     *
     * @param functionTypeEnum
     * @param exchangeQueueDto
     * @param bindingIndex
     */
    private void createRelationship(
            BeanDefinitionRegistry beanDefinitionRegistry,
            FunctionTypeEnum functionTypeEnum,
            ExchangeQueueDto exchangeQueueDto,
            String bindingIndex,
            Boolean isDelayed,
            List<EqbBeanInfo> eqbBeanInfos) {
        String exchangeName = exchangeQueueDto.getExchangeName();
        String exchangeType = exchangeQueueDto.getExchangeType();
        Boolean exchangeDurable = exchangeQueueDto.getExchangeDurable();
        Boolean exchangeAutoDelete = exchangeQueueDto.getExchangeAutoDelete();
        HashMap<String, Object> exchangeArgs = exchangeQueueDto.getExchangeArgs();
        String queueName = exchangeQueueDto.getQueueName();
        Boolean queueDurable = exchangeQueueDto.getQueueDurable();
        Boolean queueExclusive = exchangeQueueDto.getQueueExclusive();
        Boolean queueAutoDelete = exchangeQueueDto.getQueueAutoDelete();
        HashMap<String, Object> queueArgs = exchangeQueueDto.getQueueArgs();
        log.info("zlf.createRelationship.exchangeQueueDto:{}", JSON.toJSONString(exchangeQueueDto));
        String exchangeBeanName = exchangeName + bindingIndex;
        if (!beanDefinitionRegistry.containsBeanDefinition(exchangeBeanName)) {
            Class exchangeClass = this.getAbstractExchangeClass(exchangeType);
            if (Objects.isNull(exchangeClass)) {
                throw new RuntimeException("exchangeName:" + exchangeName + "未匹配到交换机类型class");
            }
            BeanDefinition exchangeBeanDefinition = this.getExchangeBeanDefinition(exchangeName, exchangeDurable, exchangeAutoDelete, exchangeArgs, exchangeClass, isDelayed);
            beanDefinitionRegistry.registerBeanDefinition(exchangeBeanName, exchangeBeanDefinition);
            log.info("zlf." + functionTypeEnum.getFunctionType() + ".Exchange注册完成,beanName:{}", exchangeName);
        }
        Integer delayType = exchangeQueueDto.getDelayType();
        if (DelayTypeEnum.TWO.getDelayType().equals(delayType)) {
            String dlxExchangeName = exchangeQueueDto.getDlxExchangeName();
            if (StringUtils.isEmpty(dlxExchangeName)) {
                throw new RuntimeException("TTL + 死信队列实现延迟队列配置参数dlxExchangeName不为空!");
            }
            String dlxExchangeType = exchangeQueueDto.getDlxExchangeType();
            if (StringUtils.isEmpty(dlxExchangeType)) {
                throw new RuntimeException("TTL + 死信队列实现延迟队列配置参数dlxExchangeType不为空!");
            }
            Boolean dlxExchangeDurable = exchangeQueueDto.getDlxExchangeDurable();
            Boolean dlxExchangeAutoDelete = exchangeQueueDto.getDlxExchangeAutoDelete();
            String dlxExchangeBeanName = dlxExchangeName + bindingIndex;
            if (!beanDefinitionRegistry.containsBeanDefinition(dlxExchangeBeanName)) {
                Class dlxExchangeClass = this.getAbstractExchangeClass(exchangeType);
                if (Objects.isNull(dlxExchangeClass)) {
                    throw new RuntimeException("dlxExchangeName:" + dlxExchangeName + "未匹配到交换机类型class");
                }
                BeanDefinition dlxExchangeBeanDefinition = this.getExchangeBeanDefinition(dlxExchangeName, dlxExchangeDurable, dlxExchangeAutoDelete, exchangeArgs, dlxExchangeClass, isDelayed);
                beanDefinitionRegistry.registerBeanDefinition(dlxExchangeBeanName, dlxExchangeBeanDefinition);
                log.info("zlf.TTL + 死信队列实现延迟队列,死信交换机注册完成,beanName:{}", dlxExchangeBeanName);
            }
            String dlxQueueName = exchangeQueueDto.getDlxQueueName();
            Boolean dlxQueueDurable = exchangeQueueDto.getDlxQueueDurable();
            Boolean dlxQueueExclusive = exchangeQueueDto.getDlxQueueExclusive();
            Boolean dlxQueueAutoDelete = exchangeQueueDto.getDlxQueueAutoDelete();
            String dlxQueueBeanName = dlxQueueName + bindingIndex;
            if (!beanDefinitionRegistry.containsBeanDefinition(dlxQueueBeanName)) {
                BeanDefinition dlxQueueBeanDefinition = this.getQueueBeanDefinition(dlxQueueName, dlxQueueDurable, dlxQueueExclusive, dlxQueueAutoDelete, new HashMap<>());
                beanDefinitionRegistry.registerBeanDefinition(dlxQueueBeanName, dlxQueueBeanDefinition);
                log.info("zlf.TTL + 死信队列实现延迟队列,死信队列注册完成,beanName:{}", dlxQueueBeanName);
            }
            String dlxKey = exchangeQueueDto.getDlxKey();
            String dlxBindingBeanName = "dlx" + Binding.class.getName() + bindingIndex + 1;
            if (!beanDefinitionRegistry.containsBeanDefinition(dlxBindingBeanName)) {
                BeanDefinition dlxBindingBeanDefinition = this.getBindingBeanDefinition(dlxQueueName, dlxExchangeName, dlxKey);
                beanDefinitionRegistry.registerBeanDefinition(dlxBindingBeanName, dlxBindingBeanDefinition);
                log.info("zlf.TTL + 死信队列实现延迟队列,死信交换机绑定队列的绑定关系注册完成,beanName:{}", dlxBindingBeanName);
            }
            EqbBeanInfo dlEqbBeanInfo = new EqbBeanInfo();
            dlEqbBeanInfo.setExchangeBeanName(dlxExchangeBeanName);
            dlEqbBeanInfo.setQueueBeanName(dlxQueueBeanName);
            dlEqbBeanInfo.setBindingBeanName(dlxBindingBeanName);
            eqbBeanInfos.add(dlEqbBeanInfo);
            queueArgs.put("x-dead-letter-exchange", dlxExchangeName);
            queueArgs.put("x-dead-letter-routing-key", dlxKey);
        }
        log.info("zlf.createRelationship.queueArgs:{}", JSON.toJSONString(queueArgs));
        String routingKey = exchangeQueueDto.getRoutingKey();
        String queueBeanName = queueName + bindingIndex;
        if (!beanDefinitionRegistry.containsBeanDefinition(queueBeanName)) {
            BeanDefinition queueBeanDefinition = this.getQueueBeanDefinition(queueName, queueDurable, queueExclusive, queueAutoDelete, queueArgs);
            beanDefinitionRegistry.registerBeanDefinition(queueBeanName, queueBeanDefinition);
            log.info("zlf." + functionTypeEnum.getFunctionType() + ".Queue注册完成,beanName:{}", queueName);
        }
        String bindingBeanName = Binding.class.getName() + bindingIndex;
        if (!beanDefinitionRegistry.containsBeanDefinition(bindingBeanName)) {
            BeanDefinition bindingBeanDefinition = this.getBindingBeanDefinition(queueName, exchangeName, routingKey);
            beanDefinitionRegistry.registerBeanDefinition(bindingBeanName, bindingBeanDefinition);
            log.info("zlf." + functionTypeEnum.getFunctionType() + ".Binding注册完成bindingIndex:{},beanName:{}", bindingIndex, Binding.class.getName() + bindingIndex);
        }
        EqbBeanInfo eqbBeanInfo = new EqbBeanInfo();
        eqbBeanInfo.setExchangeBeanName(exchangeBeanName);
        eqbBeanInfo.setQueueBeanName(queueBeanName);
        eqbBeanInfo.setBindingBeanName(bindingBeanName);
        eqbBeanInfos.add(eqbBeanInfo);
    }

    /**
     * 获取ExchangeBeanDefinition
     *
     * @param exchangeName
     * @param exchangeDurable
     * @param exchangeAutoDelete
     * @param exchangeArgs
     * @param exchangeClass
     * @return
     */
    private BeanDefinition getExchangeBeanDefinition(String exchangeName,
                                                     Boolean exchangeDurable,
                                                     Boolean exchangeAutoDelete,
                                                     HashMap<String, Object> exchangeArgs,
                                                     Class exchangeClass,
                                                     boolean delayed) {
        if (Objects.isNull(delayed)) {
            delayed = false;
        }
        BeanDefinitionBuilder exchangeBeanBdBuilder = BeanDefinitionBuilder
                .genericBeanDefinition(exchangeClass);
        exchangeBeanBdBuilder.addConstructorArgValue(exchangeName);
        if (Objects.equals(exchangeClass, CustomExchange.class)) {
            exchangeBeanBdBuilder.addConstructorArgValue("x-delayed-message");
        }
        exchangeBeanBdBuilder.addConstructorArgValue(exchangeDurable);
        exchangeBeanBdBuilder.addConstructorArgValue(exchangeAutoDelete);
        exchangeBeanBdBuilder.addConstructorArgValue(exchangeArgs);
        if (delayed) {
            exchangeBeanBdBuilder.addPropertyValue("delayed", true);
        }
        return exchangeBeanBdBuilder.getBeanDefinition();
    }

    /**
     * 获取QueueBeanDefinition
     *
     * @param queueName
     * @param durable
     * @param exclusive
     * @param autoDelete
     * @param args
     * @return
     */
    private BeanDefinition getQueueBeanDefinition(String queueName,
                                                  Boolean durable,
                                                  Boolean exclusive,
                                                  Boolean autoDelete,
                                                  Map<String, Object> args) {
        BeanDefinitionBuilder queueBeanBeanBdBuilder = BeanDefinitionBuilder
                .genericBeanDefinition(Queue.class);
        queueBeanBeanBdBuilder.addConstructorArgValue(queueName);
        queueBeanBeanBdBuilder.addConstructorArgValue(durable);
        queueBeanBeanBdBuilder.addConstructorArgValue(exclusive);
        queueBeanBeanBdBuilder.addConstructorArgValue(autoDelete);
        queueBeanBeanBdBuilder.addConstructorArgValue(args);
        return queueBeanBeanBdBuilder.getBeanDefinition();
    }

    /**
     * 获取BindingBeanDefinition
     *
     * @param queue
     * @param exchange
     * @param routingKey
     * @return
     */
    private BeanDefinition getBindingBeanDefinition(String queue,
                                                    String exchange,
                                                    String routingKey) {
        BeanDefinitionBuilder bindingBeanBeanBdBuilder = BeanDefinitionBuilder
                .genericBeanDefinition(Binding.class)
                .addConstructorArgValue(queue)
                .addConstructorArgValue(Binding.DestinationType.QUEUE)
                .addConstructorArgValue(exchange)
                .addConstructorArgValue(routingKey)
                .addConstructorArgValue(null);
        return bindingBeanBeanBdBuilder.getBeanDefinition();
    }

    /**
     * 根据交换机类型获取交换机Class类型
     *
     * @param exchangeType
     * @return
     */
    private Class getAbstractExchangeClass(String exchangeType) {
        if (ExchangeTypeEnum.DIRECT.getExchangeType().equals(exchangeType)) {
            return DirectExchange.class;
        } else if (ExchangeTypeEnum.TOPIC.getExchangeType().equals(exchangeType)) {
            return TopicExchange.class;
        } else if (ExchangeTypeEnum.FANOUT.getExchangeType().equals(exchangeType)) {
            return FanoutExchange.class;
        } else if (ExchangeTypeEnum.HEADERS.getExchangeType().equals(exchangeType)) {
            return HeadersExchange.class;
        } else if (ExchangeTypeEnum.SYSTEM.getExchangeType().equals(exchangeType)) {
            return HeadersExchange.class;
        } else if (ExchangeTypeEnum.CUSTOM.getExchangeType().equals(exchangeType)) {
            //延迟插件方式实现延迟队列,交换机类型必须定义为:CustomExchange
            return CustomExchange.class;
        }
        return null;
    }

    /**
     * 每一全局搞一个即可
     *
     * @param i
     * @return
     */
    private void registerErrorExchangeQueue(BeanDefinitionRegistry beanDefinitionRegistry, Integer i, List<EqbBeanInfo> eqbBeanInfos) {
        String errorExchangeName = ErrorExchangeQueueInfo.ERROR_EXCHANGE_PREFIX + i;
        log.info("zlf.errorExchangeName:{}", errorExchangeName);
        if (!beanDefinitionRegistry.containsBeanDefinition(errorExchangeName)) {
            BeanDefinition exchangeBeanDefinition = this.getExchangeBeanDefinition(errorExchangeName, true, false, new HashMap<>(), DirectExchange.class, false);
            beanDefinitionRegistry.registerBeanDefinition(errorExchangeName, exchangeBeanDefinition);
            log.info("zlf.ErrorExchange注册完成,beanName:{}", errorExchangeName);
        }
        String errorQueueName = ErrorExchangeQueueInfo.ERROR_QUEUE_PREFIX + i;
        log.info("zlf.errorQueueName:{}", errorQueueName);
        if (!beanDefinitionRegistry.containsBeanDefinition(errorQueueName)) {
            BeanDefinition queueBeanDefinition = this.getQueueBeanDefinition(errorQueueName, true, false, false, new HashMap<>());
            beanDefinitionRegistry.registerBeanDefinition(errorQueueName, queueBeanDefinition);
            log.info("zlf.ErrorQueue注册完成,beanName:{}", errorQueueName);
        }
        String errorRoutingKey = ErrorExchangeQueueInfo.ERROR_KEY_PREFIX + i;
        if (!beanDefinitionRegistry.containsBeanDefinition(errorRoutingKey)) {
            BeanDefinition bindingBeanDefinition = this.getBindingBeanDefinition(errorQueueName, errorExchangeName, errorRoutingKey);
            beanDefinitionRegistry.registerBeanDefinition(errorRoutingKey, bindingBeanDefinition);
            log.info("zlf.ErrorBing注册完成,beanName:{}", errorRoutingKey);
        }
        EqbBeanInfo errorEqbBeanInfo = new EqbBeanInfo();
        errorEqbBeanInfo.setExchangeBeanName(errorExchangeName);
        errorEqbBeanInfo.setQueueBeanName(errorQueueName);
        errorEqbBeanInfo.setBindingBeanName(errorRoutingKey);
        eqbBeanInfos.add(errorEqbBeanInfo);
    }

    /**
     * 注册默认交换、队列及绑定关系
     *
     * @param
     * @return
     */
    private void registerDefaultExchangeQueue(BeanDefinitionRegistry beanDefinitionRegistry, RabbitProperties rabbitProperties, Integer i, List<EqbBeanInfo> eqbBeanInfos) {
        String defaultExchangeName = rabbitProperties.getTemplate().getExchange();
        String defaultReceiveQueueName = rabbitProperties.getTemplate().getDefaultReceiveQueue();
        String defaultRoutingKey = rabbitProperties.getTemplate().getRoutingKey();
        log.info("registerDefaultExchangeQueue.defaultExchange:{},defaultReceiveQueue:{},defaultRoutingKey:{}", defaultExchangeName, defaultReceiveQueueName, defaultRoutingKey);
        if (StringUtils.isNotEmpty(defaultExchangeName)
                && StringUtils.isNotEmpty(defaultReceiveQueueName)
                && StringUtils.isNotEmpty(defaultRoutingKey)) {
            String defaultExchangeBeanName = defaultExchangeName + i;
            if (!beanDefinitionRegistry.containsBeanDefinition(defaultExchangeBeanName)) {
                BeanDefinition defaultExchangeBeanDefinition = this.getExchangeBeanDefinition(defaultExchangeName, true, false, new HashMap<>(), DirectExchange.class, false);
                beanDefinitionRegistry.registerBeanDefinition(defaultExchangeBeanName, defaultExchangeBeanDefinition);
                log.info("zlf.defaultExchange注册完成,beanName:{}", defaultExchangeName);
            }
            String defaultReceiveQueueBeanName = defaultReceiveQueueName + i;
            if (!beanDefinitionRegistry.containsBeanDefinition(defaultReceiveQueueBeanName)) {
                BeanDefinition defaultBeanDefinition = this.getQueueBeanDefinition(defaultReceiveQueueName, true, false, false, new HashMap<>());
                beanDefinitionRegistry.registerBeanDefinition(defaultReceiveQueueBeanName, defaultBeanDefinition);
                log.info("zlf.defaultReceiveQueue注册完成,beanName:{}", defaultReceiveQueueName);
            }
            String defaultBingBeanName = "default" + Binding.class.getSimpleName() + i;
            if (!beanDefinitionRegistry.containsBeanDefinition(defaultBingBeanName)) {
                BeanDefinition defaultBindingBeanDefinition = this.getBindingBeanDefinition(defaultReceiveQueueName, defaultExchangeName, defaultRoutingKey);
                beanDefinitionRegistry.registerBeanDefinition(defaultBingBeanName, defaultBindingBeanDefinition);
                log.info("zlf.defaultBinding注册完成,beanName:{}", defaultBingBeanName);
            }
            EqbBeanInfo defaultEqbBeanInfo = new EqbBeanInfo();
            defaultEqbBeanInfo.setExchangeBeanName(defaultExchangeBeanName);
            defaultEqbBeanInfo.setQueueBeanName(defaultReceiveQueueBeanName);
            defaultEqbBeanInfo.setBindingBeanName(defaultBingBeanName);
            eqbBeanInfos.add(defaultEqbBeanInfo);
        }
    }

    /**
     * 连接工厂
     *
     * @param properties
     * @return
     * @throws Exception
     */
    private RabbitConnectionFactoryBean getRabbitConnectionFactoryBean(RabbitProperties properties)
            throws Exception {
        PropertyMapper map = PropertyMapper.get();
        RabbitConnectionFactoryBean factory = new RabbitConnectionFactoryBean();
        map.from(properties::determineHost).whenNonNull().to(factory::setHost);
        map.from(properties::determinePort).to(factory::setPort);
        map.from(properties::determineUsername).whenNonNull().to(factory::setUsername);
        map.from(properties::determinePassword).whenNonNull().to(factory::setPassword);
        map.from(properties::determineVirtualHost).whenNonNull().to(factory::setVirtualHost);
        map.from(properties::getRequestedHeartbeat).whenNonNull().asInt(Duration::getSeconds)
                .to(factory::setRequestedHeartbeat);
        map.from(properties::getRequestedChannelMax).to(factory::setRequestedChannelMax);
        RabbitProperties.Ssl ssl = properties.getSsl();
        if (ssl.determineEnabled()) {
            factory.setUseSSL(true);
            map.from(ssl::getAlgorithm).whenNonNull().to(factory::setSslAlgorithm);
            map.from(ssl::getKeyStoreType).to(factory::setKeyStoreType);
            map.from(ssl::getKeyStore).to(factory::setKeyStore);
            map.from(ssl::getKeyStorePassword).to(factory::setKeyStorePassphrase);
            map.from(ssl::getTrustStoreType).to(factory::setTrustStoreType);
            map.from(ssl::getTrustStore).to(factory::setTrustStore);
            map.from(ssl::getTrustStorePassword).to(factory::setTrustStorePassphrase);
            map.from(ssl::isValidateServerCertificate)
                    .to((validate) -> factory.setSkipServerCertificateValidation(!validate));
            map.from(ssl::getVerifyHostname).to(factory::setEnableHostnameVerification);
        }
        map.from(properties::getConnectionTimeout).whenNonNull().asInt(Duration::toMillis)
                .to(factory::setConnectionTimeout);
        factory.afterPropertiesSet();
        return factory;
    }

    @Override
    public void setEnvironment(Environment environment) {
        // 通过Binder将environment中的值转成对象
        rabbitConfig = Binder.get(environment).bind(getPropertiesPrefix(RabbitConfig.class), RabbitConfig.class).get();
    }

    private String getPropertiesPrefix(Class<?> tClass) {
        return Objects.requireNonNull(AnnotationUtils.getAnnotation(tClass, ConfigurationProperties.class)).prefix();
    }


    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        log.info("========ZlfRabbitMqRegistrar.容器已经启动完成!==========");
        this.applicationContext = applicationContext;
    }

    @Override
    public void afterPropertiesSet() throws Exception {

    }


}
