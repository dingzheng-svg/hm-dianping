package com.hmdp.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.entity.RedisData;
import com.hmdp.entity.Shop;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

@Slf4j
@Component
public class RedisClient {
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    //存数据到redis
    public void set(String key, Object value, Long time, TimeUnit unit){
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value),time,unit);
    }
    //设置逻辑过期
    public void saveData2Redis(String key,Object value,Long expireTime,TimeUnit unit)  {


        com.hmdp.entity.RedisData redisData=new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(expireTime)));
        //存入redis
        stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(redisData));
    }



    /**
     * 缓存穿透-存空值
     * @param id
     * @param type
     * @return
     * @param <R>
     */
    public <R,ID> R queryWithPassThrough(String keyPrefix , ID id, Class<R> type, Function<ID,R> dbFallBack,Long time,TimeUnit unit){
        String key= keyPrefix+id;
        //从redis获取商铺信息
        String json = stringRedisTemplate.opsForValue().get(key);
        //判断redis中是否有该商铺
        if (StrUtil.isNotBlank(json)){
            //存在，直接返回
            R r = JSONUtil.toBean(json, type);
            stringRedisTemplate.expire(key,time,unit);
            return r;
        }
        //判断是否为空值（空串）
        if (json!=null){
            //为空，返回错误信息
            return null;
        }
        //不存在查询数据库
        R r = dbFallBack.apply(id);
        if (r==null){
            //商铺不存在
            //存空值到redis
            stringRedisTemplate.opsForValue().set(key,"",time, unit);
            return null;
        }

        //存在，存入redis
        stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(r),time, unit);
        //返回shop
        return r;
    }


    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);

    /**
     * 互斥锁解决缓存击穿
     * @param id
     * @return
     */
    public  <R,ID> R queryWithMutex(String keyPrefix,ID id,Class<R> type, Function<ID,R> dbFallBack,Long time,TimeUnit unit){
        R r= null;
        String lockKey="";
        try {
            String key= keyPrefix+id;
            //从redis获取商铺信息
            String json = stringRedisTemplate.opsForValue().get(key);
            //判断redis中是否有该商铺
            if (StrUtil.isNotBlank(json)){
                //存在，直接返回
                r = JSONUtil.toBean(json, type);
                stringRedisTemplate.expire(key,time,unit);
                return r;
            }
            //判断是否为空值（空串）
            if (json!=null){
                //为空，返回错误信息
                return null;
            }
            //重建缓存
            lockKey=keyPrefix+id;
            //获取互斥锁
            if (!tryLock(lockKey)){
                //获取失败，休眠
                Thread.sleep(50);
                return queryWithMutex(keyPrefix,id,type,dbFallBack,time,unit);
            }

            /*
            模拟用
            Thread.sleep(200);

             */
            //不存在查询数据库
            r = dbFallBack.apply(id);
            if (r==null){
                //商铺不存在
                //存空值到redis
                stringRedisTemplate.opsForValue().set(key,"",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
                return null;
            }

            //存在，存入redis
            stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(r),RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            //释放锁
            unlock(lockKey);

        }
        //返回shop
        return r;
    }

    /**
     * 逻辑过期解决缓存击穿
     * @param id
     * @return
     */
    public  <R,ID> R queryWithLogicalExpire(String keyPrefix,ID id,Class<R> type, Function<ID,R> dbFallBack,Long time,TimeUnit unit){

        String key= keyPrefix+id;
        //从redis获取商铺信息
        String json = stringRedisTemplate.opsForValue().get(key);
        //判断缓存是否命中
        if (StrUtil.isBlank(json)){
            //不存在
            return null;
        }
        //命中，反序列化对象为json
        RedisData redisData = JSONUtil.toBean(json, RedisData.class);
        LocalDateTime expireTime = redisData.getExpireTime();
        R r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
        //是否过期
        if(expireTime.isAfter(LocalDateTime.now())){
            //未过期返回数据
            return r;
        }
        String lockKey = RedisConstants.LOCK_SHOP_KEY+ id;
        if(tryLock(lockKey)){
            /**
             * 二次检查是否过期
             */
            json = stringRedisTemplate.opsForValue().get(key);
            if (StrUtil.isBlank(json)){
                //不存在
                return null;
            }
            //命中，反序列化对象为json
            redisData = JSONUtil.toBean(json, RedisData.class);
            expireTime = redisData.getExpireTime();
            if(expireTime.isAfter(LocalDateTime.now())){
                //未过期返回数据
                return r;
            }

            /**
             * 缓存重建
             */
            CACHE_REBUILD_EXECUTOR.submit(()->{
                try {
                    log.info("查询数据库");
                    Thread.sleep(100);
                    R r1= dbFallBack.apply(id);
                    //重建缓存
                    saveData2Redis(key,r1,time,unit);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    //释放锁
                    unlock(lockKey);
                }
            });
        }

        return r;

    }

    //获得互斥锁
    private boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", RedisConstants.LOCK_SHOP_TTL, TimeUnit.MINUTES);
        return BooleanUtil.isTrue(flag);
    }
    //释放锁
    private void unlock(String key){
        stringRedisTemplate.delete(key);
    }


}
