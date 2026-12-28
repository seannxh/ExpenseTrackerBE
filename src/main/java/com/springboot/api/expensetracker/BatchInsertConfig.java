package com.springboot.api.expensetracker;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Lets MySQL receive a batch of rows as one statement. The hosted database is a slow round trip away, so an import
 * that sends rows one at a time takes minutes. The setting only exists in MySQL's driver, hence the check.
 */
@Configuration
public class BatchInsertConfig {

    @Bean
    static BeanPostProcessor mysqlBatchRewriting() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String name) {
                if (bean instanceof HikariDataSource pool && pool.getJdbcUrl() != null && pool.getJdbcUrl().startsWith("jdbc:mysql:")) {
                    pool.addDataSourceProperty("rewriteBatchedStatements", "true");
                }
                return bean;
            }
        };
    }
}
