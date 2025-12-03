package com.zlf.dto;

import java.util.HashMap;

public class ExchangeQueueDto {
    /**
     * 功能类型：
     * Normal:普通队列
     * Delay:延迟队列
     */
    private String functionType;

    /**
     * 延迟类型实现方式：
     * 0：无延迟
     * 1：延迟插件（交换机类型必须CustomExchange）
     * 2：TTL + 死信队列
     */
    private Integer DelayType;

    /**
     * 交换机类型
     */
    private String exchangeType;

    /**
     * 交换机名称
     */
    private String exchangeName;

    /**
     * 交换机是否持久化
     */
    private boolean exchangeDurable;

    /**
     * 交换机是否自动删除
     */
    private boolean exchangeAutoDelete;

    /**
     * 队列名称
     */
    private String queueName;

    /**
     * 对列是否持久化
     */
    private boolean queueDurable;

    /**
     * 在 RabbitMQ（或其他 AMQP 兼容的消息中间件）中，当你声明一个队列时，exclusive 参数用于指定该队列是否为 排他性队列（exclusive queue）。它的作用如下：
     * <p>
     * exclusive = true 时：临时独享排他对列
     * 仅限当前连接（Connection）使用：该队列只能被声明它的那个连接（connection）访问。
     * 连接关闭时自动删除：一旦声明该队列的连接关闭（无论是否显式删除队列），队列会自动被删除。
     * 通常与 autoDelete = true 配合使用，但即使 autoDelete = false，只要连接关闭，排他队列也会被删除。
     * 其他连接无法看到或使用该队列：即使知道队列名称，其他连接也无法绑定、消费或操作该队列。
     * 典型使用场景：
     * 临时队列，比如用于 RPC 模式中的回调队列（callback queue）。
     * 客户端私有的响应队列，确保消息不会被其他客户端干扰。
     * 测试或调试时创建仅供当前会话使用的队列。
     * 注意事项：
     * 如果队列是 命名队列（即 queueName 不为空），设置 exclusive = true 仍然有效，但通常建议对排他队列使用 自动生成名称（如传入空字符串或 ""），因为名字可能冲突，且其他连接无法使用它，名字也就没有共享意义。
     * 排他性优先级高于持久化（durable）：即使设置了 durable = true，排他队列也不会被持久化到磁盘（因为其生命周期绑定到连接）。
     * 示例（Java + RabbitMQ）：
     * java
     * 编辑
     * // 声明一个排他、非持久、自动删除的临时队列
     * Queue queue = new Queue("", false, true, true, null);
     * 这会创建一个由 RabbitMQ 自动生成名称的临时私有队列，常用于消费者回复通道。
     * <p>
     * 总结：
     * <p>
     * exclusive 参数的作用是将队列限制为仅当前连接私有，并在连接关闭时自动删除，确保队列的隔离性和临时性。
     */
    private boolean queueExclusive;

    /**
     * 对列是否自动删除
     */
    private boolean queueAutoDelete;

    /**
     * 路由键
     */
    private String routingKey;


    /**
     * 死信交换机名称
     */
    private String dlxExchangeName = "";

    /**
     * 死信交换机类型
     */
    private String dlxExchangeType = "";


    /**
     * 消息投递死信路由键
     */
    private String dlxKey = "";

    /**
     * 死信交换机是否持久化
     */
    private boolean dlxExchangeDurable;

    /**
     * 死信交换机是否自动删除
     */
    private boolean dlxExchangeAutoDelete;

    /**
     * 死信队列名称
     */
    private String dlxQueueName = "";

    /**
     * 死信队列是否持久化
     */
    private boolean dlxQueueDurable;

    /**
     * 死信队列是否临时独享排他对列
     * exclusive = true 时：临时独享排他对列
     */
    private boolean dlxQueueExclusive;

    /**
     * 死信队列是否自动删除
     */
    private boolean dlxQueueAutoDelete;

    /**
     * 交换机参数
     */
    private HashMap<String, Object> exchangeArgs = new HashMap<>();

    /**
     * 队列参数
     */
    private HashMap<String, Object> queueArgs = new HashMap<>();

    public String getFunctionType() {
        return functionType;
    }

    public void setFunctionType(String functionType) {
        this.functionType = functionType;
    }

    public Integer getDelayType() {
        return DelayType;
    }

    public void setDelayType(Integer delayType) {
        DelayType = delayType;
    }

    public String getExchangeType() {
        return exchangeType;
    }

    public void setExchangeType(String exchangeType) {
        this.exchangeType = exchangeType;
    }

    public String getExchangeName() {
        return exchangeName;
    }

    public void setExchangeName(String exchangeName) {
        this.exchangeName = exchangeName;
    }

    public boolean getExchangeDurable() {
        return exchangeDurable;
    }

    public void setExchangeDurable(boolean exchangeDurable) {
        this.exchangeDurable = exchangeDurable;
    }

    public boolean getExchangeAutoDelete() {
        return exchangeAutoDelete;
    }

    public void setExchangeAutoDelete(boolean exchangeAutoDelete) {
        this.exchangeAutoDelete = exchangeAutoDelete;
    }

    public String getQueueName() {
        return queueName;
    }

    public void setQueueName(String queueName) {
        this.queueName = queueName;
    }

    public boolean getQueueDurable() {
        return queueDurable;
    }

    public void setQueueDurable(boolean queueDurable) {
        this.queueDurable = queueDurable;
    }

    public boolean getQueueExclusive() {
        return queueExclusive;
    }

    public void setQueueExclusive(boolean queueExclusive) {
        this.queueExclusive = queueExclusive;
    }

    public boolean getQueueAutoDelete() {
        return queueAutoDelete;
    }

    public void setQueueAutoDelete(boolean queueAutoDelete) {
        this.queueAutoDelete = queueAutoDelete;
    }

    public String getRoutingKey() {
        return routingKey;
    }

    public void setRoutingKey(String routingKey) {
        this.routingKey = routingKey;
    }

    public String getDlxExchangeName() {
        return dlxExchangeName;
    }

    public void setDlxExchangeName(String dlxExchangeName) {
        this.dlxExchangeName = dlxExchangeName;
    }

    public String getDlxExchangeType() {
        return dlxExchangeType;
    }

    public void setDlxExchangeType(String dlxExchangeType) {
        this.dlxExchangeType = dlxExchangeType;
    }

    public String getDlxKey() {
        return dlxKey;
    }

    public void setDlxKey(String dlxKey) {
        this.dlxKey = dlxKey;
    }

    public boolean getDlxExchangeDurable() {
        return dlxExchangeDurable;
    }

    public void setDlxExchangeDurable(boolean dlxExchangeDurable) {
        this.dlxExchangeDurable = dlxExchangeDurable;
    }

    public boolean getDlxExchangeAutoDelete() {
        return dlxExchangeAutoDelete;
    }

    public void setDlxExchangeAutoDelete(boolean dlxExchangeAutoDelete) {
        this.dlxExchangeAutoDelete = dlxExchangeAutoDelete;
    }

    public String getDlxQueueName() {
        return dlxQueueName;
    }

    public void setDlxQueueName(String dlxQueueName) {
        this.dlxQueueName = dlxQueueName;
    }

    public boolean getDlxQueueDurable() {
        return dlxQueueDurable;
    }

    public void setDlxQueueDurable(boolean dlxQueueDurable) {
        this.dlxQueueDurable = dlxQueueDurable;
    }

    public boolean getDlxQueueExclusive() {
        return dlxQueueExclusive;
    }

    public void setDlxQueueExclusive(boolean dlxQueueExclusive) {
        this.dlxQueueExclusive = dlxQueueExclusive;
    }

    public boolean getDlxQueueAutoDelete() {
        return dlxQueueAutoDelete;
    }

    public void setDlxQueueAutoDelete(boolean dlxQueueAutoDelete) {
        this.dlxQueueAutoDelete = dlxQueueAutoDelete;
    }

    public HashMap<String, Object> getExchangeArgs() {
        return exchangeArgs;
    }

    public void setExchangeArgs(HashMap<String, Object> exchangeArgs) {
        this.exchangeArgs = exchangeArgs;
    }

    public HashMap<String, Object> getQueueArgs() {
        return queueArgs;
    }

    public void setQueueArgs(HashMap<String, Object> queueArgs) {
        this.queueArgs = queueArgs;
    }

}
