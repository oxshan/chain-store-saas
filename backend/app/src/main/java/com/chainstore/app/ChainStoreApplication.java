package com.chainstore.app;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.chainstore")
@MapperScan(basePackages = "com.chainstore", annotationClass = Mapper.class)
public class ChainStoreApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChainStoreApplication.class, args);
    }
}
