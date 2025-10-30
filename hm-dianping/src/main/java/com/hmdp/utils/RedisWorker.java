package com.hmdp.utils;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

@Component
public class RedisWorker {
    @Autowired
    private StringRedisTemplate stringRedisTemplate;


    public static final long BEGIN_TIMESTAMP=1761177600L;
    public long nextId(String keyPrefix){
        //生成时间戳
        LocalDateTime now = LocalDateTime.now();
        long nowSecond = now.toEpochSecond(ZoneOffset.UTC);
        long timestamp =nowSecond-BEGIN_TIMESTAMP;
        //生成序列号
        String nowDate = now.format(DateTimeFormatter.ofPattern("yyyy:MM:dd"));
        Long count = stringRedisTemplate.opsForValue().increment("icr:" + keyPrefix + ":" + nowDate);

        return timestamp << 32 | count;
    }

    public static void main(String[] args) {
        LocalDateTime localDateTime = LocalDateTime.of(2025, 10, 23, 0, 0);
        long epochSecond = localDateTime.toEpochSecond(ZoneOffset.UTC);

        System.out.println(epochSecond);
    }
}
