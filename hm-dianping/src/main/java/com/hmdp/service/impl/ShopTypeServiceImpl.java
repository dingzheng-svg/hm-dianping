package com.hmdp.service.impl;

import cn.hutool.json.JSONUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements IShopTypeService {


    @Autowired
    private StringRedisTemplate stringRedisTemplate;


    /**
     * 结合redis查询商铺类型
     * @return
     */
    @Override
    public Result cacheList() {
        String shopTypeKey= RedisConstants.CACHE_SHOP_TYPE_KEY;
        //在redis中查询商铺类型
        Map<Object, Object> shopTypeMap = stringRedisTemplate.opsForHash().entries(shopTypeKey);
        List<ShopType> cacheShopTypes=new ArrayList<>();
        //redis中存在商铺类型
        if(!shopTypeMap.isEmpty()){
            //遍历集合获得每一个ShopType对象
            shopTypeMap.forEach((key,value)->{
                ShopType shopType = JSONUtil.toBean(value.toString(), ShopType.class);
                cacheShopTypes.add(shopType);
            });
            return Result.ok(cacheShopTypes);
        }

        //redis中不存在商铺类型,去mysql中查询
        List<ShopType> DBShopTypes= query().orderByAsc("sort").list();

        //存入redis
        Map<String,String> map=new HashMap<>();
        DBShopTypes.forEach(shopType -> {
            String shopTypeJson=JSONUtil.toJsonStr(shopType);
            map.put(shopType.getId().toString(),shopTypeJson);
        });
        stringRedisTemplate.opsForHash().putAll(shopTypeKey,map);
        stringRedisTemplate.expire(shopTypeKey,RedisConstants.CACHE_SHOP_TYPE_TTL, TimeUnit.SECONDS);

        //返回商铺类型
        return Result.ok(DBShopTypes);
    }
}
