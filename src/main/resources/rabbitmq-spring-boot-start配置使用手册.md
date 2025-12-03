rabbitmq-spring-boot-start配置使用手册

[TOC]



# 1.yaml配置如下

rps中的每一个都可以按照Sping官方的RabbitAutoConfiguration自动装配的RabbitProperties的样式来配置，做到了实现配置多个rabbitMq服务器配置和一个rabbitMq服务器下可以配置多个不同类型的交换机和队列进行绑定，还实现了普通队列发送消息、

一：延迟插件实现延迟队列

交换机类型必须CustomExchange

二：TTL + 死信队列/延迟交换机实现延迟队列

三： 延迟交换机 + 消息设置setHeader("x-delay", xxx)

以下配置了两个不同的rabbitMq服务器，每一个rabbitMq服务器对应多个队列，还配置了两个相同的rabbitMq服务器，只不过两个相同的rabbitMq服务器有不同的交换机，都是一个rabbitMq服务器可以对应相同的一套配置，代码功能服用性强，也方便快捷

```yaml
## 配置需要保证唯一不重复(eqps中的每一的index唯一,一般配置成递增的,队列交换机绑定关系的bean注入都是根据rps的List下标+eqps中index下标注入保证了唯一性)
zlf:
  rabbit:
    rps:
      ## 如果virtual-host不同,在配置一个即可,addresses不同也是可以在配置,eqps的下标以之对应上即可
      - rabbitmq:
        virtual-host: /dyict-uat
        addresses: ip
        port: 5672
        username: "admin"
        password: "admin"
        # 启用 returns 监听
        # publisherConfirmType: CORRELATED(默认是这个) 发布确认模式需要publisher-returns: true 和 template的retry 还有listener 还需要配置confirmCallbackBeanName确认回到的beanName 发消息需要带上这个CorrelationData
        publisher-returns: true
        # 全局 mandatory
        template:
          exchange: zlf.dfe1
          routingKey: zlf.dfe1.key1
          defaultReceiveQueue: zlf.df.q1
          # mandatory: true   # ← 关键配置 消息回退开启强制回调 和 publisher-returns: true 要配置使用 retry 还有配置messageRecovererClassName没有错误队列则会重试3次往默认队列上发消息
          retry:
            enabled: true
        listener:
          simple:
            retry:
              enabled: true
            acknowledge-mode: manual   # 手动确认关键配置
            concurrency: 1
            prefetch: 1
        cache:
          channel:
            size: 10
            checkout-timeout: 10000
        confirmCallbackBeanName: confirmCallback1
        # returnCallbackBeanName: returnCallback1
        hasErrorExchangeQueue: true
        messageRecovererClassName: RepublishMessageRecoverer
        eqs:
          - function-type: Delay
            delay-type: 1
            exchange-type: custom
            exchange-name: zlf.delay.test1
            exchange-durable: true
            exchange-autoDelete: false
            queue-name: delay.test1
            queue-durable: true
            queue-exclusive: false
            queue-auto-delete: false
            routing-key: delay.test1.key
            exchange-args:
              x-delayed-type: direct
            queue-args: { }
          - function-type: Normal
            delay-type: 0
            exchange-type: direct
            exchange-name: zlf.normal.test1
            queue-name: normal.test1
            routing-key: normal.test1.key
            exchange-args: {}
            queue-args: {}
          - function-type: Delay
            delay-type: 2
            exchange-type: direct
            exchange-name: zlf.delay.test2
            queue-name: delay.test2
            ## 不用监听正常的队列,直接根据同一个路由键去路由,然后监听死信队列
            routing-key: zlf.delay-test2-key
            dlx-exchange-name: zlf.dlx-test1
            dlx-exchange-type: direct
            dlx-queue-name: dlx-test1
            dlx-key: zlf.dlx-test1-key
            exchange-args: {}
            queue-args: {}
              # queue-args:的x-dead-letter-exchange和x-dead-letter-routing-key代码里会自动关联绑定的
              # x-dead-letter-exchange: zlf.dlx-test1
            # x-dead-letter-routing-key: zlf.dlx-test1-key
            ## 单位毫秒 30s
            # x-message-ttl: 30000 这个参数是非必要参数,可以设置也可以设置
```



# 2.引入pom依赖如下

## 2.1 引入项目resources下libs中的jar包依赖如下

右键点击rabbitmq-spring-boot-start-1.0-SNAPSHOT.jar将该jar包手动导入（add as Library）,复制该jar包到resources下libs，若果maven自动导入就不用右键手动导入

```xml
<dependency>
    <groupId>io.gitee.bigbigfeifei</groupId>
    <artifactId>rabbitmq-spring-boot-start</artifactId>
    <version>2.0.0</version>
    <scope>system</scope>
    <systemPath>${pom.basedir}/src/main/resources/libs/rabbitmq-spring-boot-start-2.0.0.jar</systemPath>
</dependency>
```



## 2.2引入maven私服依赖如下

```xml
<dependency>
    <groupId>io.gitee.bigbigfeifei</groupId>
    <artifactId>rabbitmq-spring-boot-start</artifactId>
    <version>2.0.0</version>
</dependency>
```



# 3.启动类配置如下

```java
@EnableZlfRabbitMq
@SpringBootApplication(exclude = {
        RabbitAutoConfiguration.class})
```



# 4.项目中测试发送消息如下

Controller测试可以根据rps的下标 + eqps的index下标来复制多个Controlle类，只需要调用api设置这两个下标对应解析即可发送

 rabbitService.sendMsg6(0, 0, msg);

 rabbitService.sendMsg6(1, 0, msg);

 rabbitService.sendMsg6(2, 0, msg);

，，，，，，，，，，

上面配置了三个下标组合就有以下几种：

0 0 / 01 /11
1 0 / 11 /12

2 0 / 21 / 22

可以复制Controller1、Controller2、Controller3，，，，，，，调用时候只需要指定下标组合即可发送消息

```java
@Slf4j
@Service("confirmCallback1")
public class ConfirmCallback1 implements RabbitTemplate.ConfirmCallback {
    @Override
    public void confirm(CorrelationData correlationData, boolean ack, String cause) {
        log.info("confirmCallback1.confirm.correlationData:{},ack:{},cause:{}", JSON.toJSONString(correlationData), ack, cause);
    }

}
```

```java
@Slf4j
@Service("confirmCallback1")
public class ConfirmCallback1 implements RabbitTemplate.ConfirmCallback {
    @Override
    public void confirm(CorrelationData correlationData, boolean ack, String cause) {
        log.info("confirmCallback1.confirm.correlationData:{},ack:{},cause:{}", JSON.toJSONString(correlationData), ack, cause);
    }

}
```

```java
@Data
public class Student implements Serializable {

    private static final long serialVersionUID = 6348998982389327785L;

    private String name;

    private Integer age;

    private String sex;

}
```

```java
package xxxx.controller;

import com.dy.corporate.member.utils.SpringUtils;
import com.zlf.constants.ZlfMqRegistrarBeanNamePrefix;
import com.zlf.service.RabbitService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("rabbit")
public class RabbitMqTestController {

       /**
         * 延迟插件实现延迟消息发送
         *
         * @return
         */
        @GetMapping("/sendDelayMsg2")
        public String sendDelayMsg2() {
            Student student = new Student();
            student.setName("张三");
            student.setSex("男");
            student.setAge(18);
            RabbitTemplate rabbitTemplate = (RabbitTemplate) ZlfMqSpringUtils.getBean(ZlfMqRegistrarBeanNamePrefix.rabbitTemplatePrefix + 0);
            CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
            rabbitTemplate.convertAndSend("zlf.delay.test1", "delay.test1.key", student, (message) -> {
                Long expTime = 1000L * 3;
                message.getMessageProperties().setHeader("x-delay", expTime);
                return message;
            }, correlationData);
            return "ok";
        }
    
        /**
         * 延迟插件消息发送,有返回值的消息发送
         *
         * @return
         */
        @GetMapping("/sendDelayMsg3")
        public String sendDelayMsg3() {
            Student student = new Student();
            student.setName("张三");
            student.setSex("男");
            student.setAge(18);
            RabbitTemplate rabbitTemplate = (RabbitTemplate) ZlfMqSpringUtils.getBean(ZlfMqRegistrarBeanNamePrefix.rabbitTemplatePrefix + 0);
            //rabbitTemplate.setUserCorrelationId(true);
            rabbitTemplate.setReplyTimeout(15_000);//15s
            //rabbitTemplate.setUseTemporaryReplyQueues(true);//Template中配置的默认队列无效,会被RepublishMessageRecoverer发送到错误队列(相当于一个全局死信队列兜底)
            CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
            Student result = (Student) rabbitTemplate.convertSendAndReceive("zlf.delay.test1", "delay.test1.key", student, (message) -> {
                Long expTime = 1000L * 3;
                message.getMessageProperties().setHeader("x-delay", expTime);
                //message.getMessageProperties().setReplyTo("error.queue0");//无需设置,消息自动设置一个ReplyTo的消息heard的ReplyTo属性,这里设置的值是无效的,随便一个最后都会被覆盖为默认的值
                //message.getMessageProperties().setCorrelationId(correlationData.getId()); rabbitTemplate.setUserCorrelationId(true);这两个配套使用
                return message;
            }, correlationData);
            return JSON.toJSONString(result);
        }
    
        /**
         * 普通消息发送
         *
         * @return
         */
    
        @GetMapping("/sendMsg4")
        public String sendMsg4() {
            Student student = new Student();
            student.setName("张三");
            student.setSex("男");
            student.setAge(18);
            RabbitTemplate rabbitTemplate = (RabbitTemplate) ZlfMqSpringUtils.getBean(ZlfMqRegistrarBeanNamePrefix.rabbitTemplatePrefix + 0);
            CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
            rabbitTemplate.convertAndSend("zlf.normal.test1", "normal.test1.key", student, correlationData);
            return "ok";
        }
    
    
        /**
         * 发送延迟消息到普通队列绑定了死信队列的消息发送
         *
         * @return
         */
        @GetMapping("/sendDelayMsg5")
        public String sendDelayMsg5() {
            Student student = new Student();
            student.setName("张三");
            student.setSex("男");
            student.setAge(18);
            RabbitTemplate rabbitTemplate = (RabbitTemplate) ZlfMqSpringUtils.getBean(ZlfMqRegistrarBeanNamePrefix.rabbitTemplatePrefix + 0);
            CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
            rabbitTemplate.convertAndSend("zlf.delay.test2", "zlf.delay-test2-key", student, (message) -> {
                Long expTime = 1000L * 3;
                message.getMessageProperties().setHeader("x-delay", expTime);
                return message;
            }, correlationData);
            return "ok";
        }

}
```

项目utils下放入SpringUtils类：

```java
package xxx.utils;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.stereotype.Component;

/**
 * @author zlf
 * @description spring上下文工具类
 * @date 2024/03/11
 **/
@Component
public class SpringUtils implements ApplicationContextAware {
    private static final Logger logger = LoggerFactory.getLogger(SpringUtils.class);
    private static ApplicationContext applicationContext;

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        logger.info("应用程序上下文 ： [{}]", "开始初始化");
        SpringUtils.applicationContext = applicationContext;
        logger.info("应用程序上下文 ： [{}]", "初始化完成");
    }

    /**
     * 获取applicationContext
     *发给
     * @return
     */
    public static ApplicationContext getApplicationContext() {
        return applicationContext;
    }

    /**
     * 通过name获取 Bean.
     *
     * @param name
     * @return
     */
    public static Object getBean(String name) {
        return getApplicationContext().getBean(name);
    }

    /**
     * 通过class获取Bean.
     *
     * @param clazz
     * @param <T>
     * @return
     */
    public static <T> T getBean(Class<T> clazz) {
        return getApplicationContext().getBean(clazz);
    }

    /**
     * 通过name,以及Clazz返回指定的Bean
     *
     * @param name
     * @param clazz
     * @param <T>
     * @return
     */
    public static <T> T getBean(String name, Class<T> clazz) {
        return getApplicationContext().getBean(name, clazz);
    }

}
```

以上测试用例MqConsumer都是可以正常消费到对应队列中的消息的



# 5.项目中消费消息代码示例

消费者中只需要指定对应的消费监听工厂即可，监听工厂配置如下：

ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory  + 下标，

然后指定对应的监听工厂配置下标即可，经过测试上面的发送消息，监听消费都是正常的

```java
import com.alibaba.fastjson.JSON;
import com.rabbitmq.client.Channel;
import com.zlf.constants.ZlfMqRegistrarBeanNamePrefix;
import lombok.extern.slf4j.Slf4j;
import org.example.Student;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;


@Slf4j
@Component
public class MqConsumer {

    /**
     * 延迟插件实现延迟队列监听队列消息
     *
     * @param message
     * @param channel
     * @throws IOException
     */
    @RabbitHandler
    @RabbitListener(queues = "delay.test1", containerFactory = ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory + 0)
    public void mqConsumer1(Message message, Channel channel) throws IOException {
        String msg = new String(message.getBody(), "UTF-8");
        try {
            Student student = JSON.parseObject(message.getBody(), Student.class);
            log.info("mqConsumer1=====>student:{}", JSON.toJSONString(student));
            int i = 1;
            i = i / 0;
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (Exception e) {
            log.error("mqConsumer1消费异常:{}", e.getMessage());
            channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
            log.error("mqConsumer1消费异常异常消息msg:{}", JSON.toJSONString(message));
            throw e;
        }
    }

    /**
     * 延迟插件实现延迟队列监听队列消息(有返回值的监听消费)
     * 正确姿势
     * try{
     * Student student = JSON.parseObject(message.getBody(), Student.class);
     * log.info("mqConsumer1=====>student:{}", JSON.toJSONString(student));
     * int i = 1;
     * i = i / 0;
     * channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
     * student.setName("李四");
     * return student;
     * }catch{
     * throw new xxxxException();
     * }
     *
     * @param message
     * @param channel
     * @return
     * @throws IOException
     */
    /*@RabbitHandler
    @RabbitListener(queues = "delay.test1", containerFactory = ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory + 0)
    public Student mqConsumer2(Message message, Channel channel) throws IOException {
        String msg = new String(message.getBody(), "UTF-8");
        try {
            log.info("mqConsumer2=====>msg:{}", msg);
            Student student = JSON.parseObject(message.getBody(), Student.class);
            log.info("mqConsumer2=====>student:{}", JSON.toJSONString(student));
            //int i = 1;
            //i = i / 0;
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
            student.setName("李四");
            return student;
        } catch (Exception e) {
            log.error("mqConsumer1消费异常:{}", e.getMessage());
            channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
            log.error("mqConsumer1消费异常异常消息msg:{}", JSON.toJSONString(message));
        }
        return null;
    }*/

    /**
     * 错误队列消息监听消费
     *
     * @param message
     * @param channel
     * @throws IOException
     */
    @RabbitHandler
    @RabbitListener(queues = "error.queue0", containerFactory = ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory + 0)
    public void mqConsumerError0(Message message, Channel channel) throws IOException {
        String msg = new String(message.getBody(), "UTF-8");
        try {
            log.info("mqConsumerError0=====>msg:{}", msg);
            Student student = JSON.parseObject(message.getBody(), Student.class);
            log.info("mqConsumerError0=====>student:{}", JSON.toJSONString(student));
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (Exception e) {
            log.error("mqConsumerError0消费异常:{}", e.getMessage());
            channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
            log.error("mqConsumer1消费异常异常消息msg:{}", JSON.toJSONString(message));
        }
    }

    /**
     * 默认队列消息监听消费
     *
     * @param message
     * @param channel
     * @throws IOException
     */
    @RabbitHandler
    @RabbitListener(queues = "zlf.df.q1", containerFactory = ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory + 0)
    public void mqConsumerDefaultQ(Message message, Channel channel) throws IOException {
        String msg = new String(message.getBody(), "UTF-8");
        try {
            //log.info("mqConsumer1=====>msg:{}", msg);
            Student student = JSON.parseObject(message.getBody(), Student.class);
            log.info("mqConsumerDefaultQ=====>student:{}", JSON.toJSONString(student));
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (Exception e) {
            log.error("mqConsumerDefaultQ:{}", e.getMessage());
            channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
            log.error("mqConsumer1消费异常异常消息msg:{}", JSON.toJSONString(message));
        }
    }

    /**
     * 普通队列消息消费监听
     *
     * @param message
     * @param channel
     * @throws IOException
     */
    @RabbitHandler
    @RabbitListener(queues = "normal.test1", containerFactory = ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory + 0)
    public void mqConsumerNormalQ(Message message, Channel channel) throws IOException {
        String msg = new String(message.getBody(), "UTF-8");
        try {
            log.info("mqConsumerNormalQ=====>msg:{}", msg);
            Student student = JSON.parseObject(message.getBody(), Student.class);
            log.info("mqConsumerNormalQ=====>student:{}", JSON.toJSONString(student));
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (Exception e) {
            log.error("mqConsumerNormalQ:{}", e.getMessage());
            channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
            log.error("mqConsumer1消费异常异常消息msg:{}", JSON.toJSONString(message));
        }
    }

    /**
     * 普通队列消息消费监听(绑定了死信队列)
     *
     * @param message
     * @param channel
     * @throws IOException
     */
    @RabbitHandler
    @RabbitListener(queues = "delay.test2", containerFactory = ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory + 0)
    public void mqConsumerDelayNormalQ(Message message, Channel channel) throws IOException {
        String msg = new String(message.getBody(), "UTF-8");
        try {
            log.info("mqConsumerDelayNormalQ=====>msg:{}", msg);
            Student student = JSON.parseObject(message.getBody(), Student.class);
            log.info("mqConsumerDelayNormalQ=====>student:{}", JSON.toJSONString(student));
            //int i = 1;
            //i = i / 0;
            //channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
            channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
        } catch (Exception e) {
            log.error("mqConsumerDelayNormalQ:{}", e.getMessage());
            /*channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
            log.error("mqConsumer1消费异常异常消息msg:{}", JSON.toJSONString(message));*/
        }
    }

    /**
     * 死信队列消息监听
     *
     * @param message
     * @param channel
     * @throws IOException
     */
    @RabbitHandler
    @RabbitListener(queues = "dlx-test1", containerFactory = ZlfMqRegistrarBeanNamePrefix.simpleRabbitListenerContainerFactory + 0)
    public void mqConsumerDlxQ(Message message, Channel channel) throws IOException {
        String msg = new String(message.getBody(), "UTF-8");
        try {
            log.info("mqConsumerDlxQ=====>msg:{}", msg);
            Student student = JSON.parseObject(message.getBody(), Student.class);
            log.info("mqConsumerDlxQ=====>student:{}", JSON.toJSONString(student));
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (Exception e) {
            log.error("mqConsumerDlxQ:{}", e.getMessage());
            /*channel.basicNack(
                    message.getMessageProperties().getDeliveryTag(), // deliveryTag
                    false,  // multiple = false：只拒绝当前消息
                    false   // requeue = false：不重试，走死信队列（没有死信队列则消息直接被丢弃）
            );
            log.error("mqConsumer1消费异常异常消息msg:{}", JSON.toJSONString(message));*/
        }
    }

}
```



# 6.mq管理后台交换机队列创建及路由绑定关系
按照上面的步骤配置，项目启动之后去管理后台查看即可


