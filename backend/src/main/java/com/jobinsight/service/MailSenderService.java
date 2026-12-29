package com.jobinsight.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * 轻量 SMTP 邮件发送服务（按需启用，未配置时不阻塞启动）
 */
@Slf4j
@Service
public class MailSenderService {

    @Value("${jobinsight.mail.enabled:false}")
    private boolean mailEnabled;

    @Value("${jobinsight.mail.host:}")
    private String host;

    @Value("${jobinsight.mail.port:465}")
    private int port;

    @Value("${jobinsight.mail.username:}")
    private String username;

    @Value("${jobinsight.mail.password:}")
    private String password;

    @Value("${jobinsight.mail.from:}")
    private String from;

    @Value("${jobinsight.mail.ssl:true}")
    private boolean ssl;

    public boolean isConfigured() {
        return mailEnabled && StringUtils.hasText(host) && StringUtils.hasText(username) && StringUtils.hasText(password);
    }

    public boolean sendPlainText(String to, String subject, String body) {
        if (!isConfigured()) {
            log.info("[MAIL-SKIP] Mail not enabled. Would send to={} subject={}", to, subject);
            return false;
        }
        try {
            JavaMailSenderImpl sender = new JavaMailSenderImpl();
            sender.setHost(host);
            sender.setPort(port);
            sender.setUsername(username);
            sender.setPassword(password);
            sender.setDefaultEncoding(StandardCharsets.UTF_8.name());

            Properties props = sender.getJavaMailProperties();
            props.put("mail.transport.protocol", "smtp");
            props.put("mail.smtp.auth", "true");
            props.put("mail.smtp.connectiontimeout", "8000");
            props.put("mail.smtp.timeout", "8000");
            if (ssl) {
                props.put("mail.smtp.ssl.enable", "true");
                props.put("mail.smtp.socketFactory.class", "javax.net.ssl.SSLSocketFactory");
            } else {
                props.put("mail.smtp.starttls.enable", "true");
            }

            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(StringUtils.hasText(from) ? from : username);
            msg.setTo(to);
            msg.setSubject(subject);
            msg.setText(body);
            sender.send(msg);
            log.info("Sent email to={} subject={}", to, subject);
            return true;
        } catch (Exception ex) {
            log.error("Failed to send email to={}: {}", to, ex.getMessage());
            return false;
        }
    }
}
