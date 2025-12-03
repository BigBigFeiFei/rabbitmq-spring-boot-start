package com.zlf.dto;

import lombok.Data;

/**
 * 交换机、队列、绑定关系beanName
 */
@Data
public class EqbBeanInfo {

    /**
     * 对应下标
     */
    private Integer index;

    /**
     * 交换机beanName
     */
    private String exchangeBeanName;

    /**
     * 队列beanName
     */
    private String queueBeanName;

    /**
     * 绑定关系beanName
     */
    private String bindingBeanName;

}
