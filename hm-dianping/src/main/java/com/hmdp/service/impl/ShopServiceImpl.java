package com.hmdp.service.impl;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSON;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.entity.RedisData;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private RedisClient redisClient;
    /**
     * 结合redis按照id查询商铺
     * @param id
     * @return
     */
    @Override
    public Result queryById(Long id) {

        Shop shop = redisClient.queryWithPassThrough(RedisConstants.CACHE_SHOP_KEY,id,Shop.class, this::getById,RedisConstants.CACHE_SHOP_TTL,TimeUnit.MINUTES);
        if(shop==null){
            return Result.fail("店铺不存在");
        }
        return Result.ok(shop);
    }

/*    public static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);

    *//**
     * 逻辑过期解决缓存击穿
     * @param id
     * @return
     *//*
    private Shop queryWithLogicalExpire(Long id){

        String key= RedisConstants.CACHE_SHOP_KEY+id;
        //从redis获取商铺信息
        String shopJson = stringRedisTemplate.opsForValue().get(key);
        //判断缓存是否命中
        if (StrUtil.isBlank(shopJson)){
            //不存在
            return null;
        }
        //命中，反序列化对象为json
        RedisData redisData = JSONUtil.toBean(shopJson, RedisData.class);
        LocalDateTime expireTime = redisData.getExpireTime();
        Shop shop = JSONUtil.toBean((JSONObject) redisData.getData(), Shop.class);
        //是否过期
        if(expireTime.isAfter(LocalDateTime.now())){
            //未过期返回数据
            return shop;
        }
        String lockKey = RedisConstants.LOCK_SHOP_KEY + id;
        if(tryLock(lockKey)){
            *//**
             * 二次检查是否过期
             *//*
            shopJson = stringRedisTemplate.opsForValue().get(key);
            if (StrUtil.isBlank(shopJson)){
                //不存在
                return null;
            }
            //命中，反序列化对象为json
            redisData = JSONUtil.toBean(shopJson, RedisData.class);
            expireTime = redisData.getExpireTime();
            if(expireTime.isAfter(LocalDateTime.now())){
                //未过期返回数据
                return shop;
            }

            *//**
             * 缓存重建
             *//*
            CACHE_REBUILD_EXECUTOR.submit(()->{
                try {
                    //重建缓存
                    saveShop2Redis(id,20L);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    //释放锁
                    unlock(lockKey);
                }
            });
        }

        return shop;

    }


    *//**
     * 缓存预热
     * @param id
     * @param expireTime
     *//*
    public void saveShop2Redis(Long id,Long expireTime) throws InterruptedException {
        //1.查询商铺数据
        Shop shop= getById(id);
        Thread.sleep(100);
        RedisData redisData=new RedisData();
        redisData.setData(shop);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(expireTime));
        //存入redis
        stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY+id,JSONUtil.toJsonStr(redisData));
    }


    *//**
     * 互斥锁解决缓存击穿
     * @param id
     * @return
     *//*
    private Shop queryWithMutex(Long id){
        Shop shop = null;
        String lockKey="";
        try {
            String key= RedisConstants.CACHE_SHOP_KEY+id;
            //从redis获取商铺信息
            String shopJson = stringRedisTemplate.opsForValue().get(key);
            //判断redis中是否有该商铺
            if (StrUtil.isNotBlank(shopJson)){
                //存在，直接返回
                shop = JSONUtil.toBean(shopJson, Shop.class);
                stringRedisTemplate.expire(key,RedisConstants.CACHE_SHOP_TTL,TimeUnit.MINUTES);
                return shop;
            }
            //判断是否为空值（空串）
            if (shopJson!=null){
                //为空，返回错误信息
                return null;
            }
            //重建缓存
            lockKey=RedisConstants.LOCK_SHOP_KEY+id;
            //获取互斥锁
            if (!tryLock(lockKey)){
                //获取失败，休眠
                Thread.sleep(50);
                return queryWithMutex(id);
            }

            *//*
            模拟用
            Thread.sleep(200);

             *//*
            //不存在查询数据库
            shop = getById(id);
            if (shop==null){
                //商铺不存在
                //存空值到redis
                stringRedisTemplate.opsForValue().set(key,"",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
                return null;
            }

            //存在，存入redis
            stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(shop),RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            //释放锁
            unlock(lockKey);

        }
        //返回shop
        return shop;
    }

    *//**
     * 缓存穿透
     * @param id
     * @return
     *//*
    private Shop queryWithPassThrough(Long id){
        String key= RedisConstants.CACHE_SHOP_KEY+id;
        //从redis获取商铺信息
        String shopJson = stringRedisTemplate.opsForValue().get(key);
        //判断redis中是否有该商铺
        if (StrUtil.isNotBlank(shopJson)){
            //存在，直接返回
            Shop shop = JSONUtil.toBean(shopJson, Shop.class);
            stringRedisTemplate.expire(key,RedisConstants.CACHE_SHOP_TTL,TimeUnit.MINUTES);
            return shop;
        }
        //判断是否为空值（空串）
        if (shopJson!=null){
            //为空，返回错误信息
            return null;
        }
        //不存在查询数据库
        Shop shop = getById(id);
        if (shop==null){
            //商铺不存在
            //存空值到redis
            stringRedisTemplate.opsForValue().set(key,"",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);
            return null;
        }

        //存在，存入redis
        stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(shop),RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        //返回shop
        return shop;
    }


    //获得互斥锁
    private boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", RedisConstants.LOCK_SHOP_TTL, TimeUnit.MINUTES);
        return BooleanUtil.isTrue(flag);
    }
    //释放锁
    private void unlock(String key){
        stringRedisTemplate.delete(key);
    }*/

    /**
     * 根据id更新Shop，同时更新redis
     * @param shop
     * @return
     */
    @Override
    public Result update(Shop shop) {
        //更新数据库
        updateById(shop);
        //删除缓存
        stringRedisTemplate.delete(RedisConstants.CACHE_SHOP_KEY+shop.getId());
        return Result.ok();
    }

    @Override
    public Result queryShopType(Integer typeId, Integer current, Double x, Double y) {
        if (x==null || y==null){
            // 根据类型分页查询
            Page<Shop> page = query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            // 返回数据
            return Result.ok(page.getRecords());
        }
        //计算分页参数
        int from=(current-1)*5;
        int end=current*5;
        String key=RedisConstants.SHOP_GEO_KEY+typeId;
        GeoResults<RedisGeoCommands.GeoLocation<String>> search = stringRedisTemplate.opsForGeo().search(
                key,
                GeoReference.fromCoordinate(x, y),
                new Distance(5000),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(end)
        );
        if (search==null){
            return Result.ok(Collections.emptyList());
        }

        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> content = search.getContent();
        List<Long> ids=new ArrayList<>();
        Map<Long,Distance> distanceMap=new HashMap<>(content.size());
        if (content.size()<from){
            return Result.ok(Collections.emptyList());
        }
        //分页
        content.stream().skip(from).forEach(result->{
            //获取店铺
            Long shopId = Long.valueOf(result.getContent().getName());
            ids.add(shopId);
            //获取距离
            Distance distance = result.getDistance();
            distanceMap.put(shopId,distance);
        });
        String join = StrUtil.join(",", ids);
        List<Shop> shops = query().in("id", ids).last("order by field(id," + join + ")").list();
        for (Shop shop : shops) {
            //设置距离
            shop.setDistance(distanceMap.get(shop.getId()).getValue());
        }
    return Result.ok(shops);
    }
}
