package com.jobinsight.service.etl;

import com.jobinsight.entity.Job;

/**
 * 岗位发布/激活事件：在事务提交后异步触发订阅规则匹配与站内预警通知
 */
public record JobPublishedEvent(Job job) {}
