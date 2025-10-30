package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.service.IFollowService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IUserService;
import com.hmdp.utils.UserHolder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IUserService userService;
    @Override
    public Result follow(Long id,Boolean isFollow) {
        UserDTO user = UserHolder.getUser();
        //判断用户是否登录
        if(user==null){
            return Result.fail("用户未登录");
        }
        //获取用户id
        Long userId = user.getId();
        //关注列表名称
        String key="follows:"+userId;
        //判断用户是想关注还是取消关注
        if (isFollow){
            //关注
            Follow follow = new Follow();
            follow.setUserId(userId);
            follow.setFollowUserId(id);
            boolean save = save(follow);

            if (save){
                //将关注的用户id存入redis
                stringRedisTemplate.opsForSet().add(key,id.toString());
            }

        }else {
            //取消关注
            boolean remove = remove(new QueryWrapper<Follow>().eq("user_id", userId).eq("follow_user_id", id));
            if (remove){
                //删除redis中关注的用户
                stringRedisTemplate.opsForSet().remove(key,id);
            }

        }

        return Result.ok();
    }

    /**
     * 查看是否关注
     * @param id
     * @return
     */
    @Override
    public Result isFollow(Long id) {
        UserDTO user = UserHolder.getUser();
        if (user==null){
            return Result.fail("用户未登录");
        }
        Long userId = user.getId();
        int count = query().eq("user_id", userId).eq("follow_user_id", id).count();
        return Result.ok(count>0);
    }

    /**
     * 共同关注
     * @param id
     * @return
     */
    @Override
    public Result followCommons(Long id) {
        UserDTO user = UserHolder.getUser();
        //判断用户是否登录
        if (user==null){
            return Result.fail("用户未登录");
        }
        Long userId = user.getId();
        //获取共同关注
        Set<String> intersect = stringRedisTemplate.opsForSet().intersect("follows:" + userId, "follows:" + id);
        //解析共同关注
        if (intersect==null){
            return Result.ok("没有共同好友");
        }
        List<Long> collect = intersect.stream().map(Long::valueOf).collect(Collectors.toList());
        //封装返回值
        List<UserDTO> userDTOS = userService.listByIds(collect)
                .stream()
                .map(u -> BeanUtil.copyProperties(u, UserDTO.class))
                .collect(Collectors.toList());

        return Result.ok(userDTOS);


    }
}
