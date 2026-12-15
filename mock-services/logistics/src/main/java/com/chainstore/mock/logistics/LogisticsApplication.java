package com.chainstore.mock.logistics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 物流模拟（仿快递 100 实时查询与订阅推送）。目前只是可运行的空骨架，待实现的接口见本目录 README。 */
@SpringBootApplication
public class LogisticsApplication {

    public static void main(String[] args) {
        SpringApplication.run(LogisticsApplication.class, args);
    }
}
