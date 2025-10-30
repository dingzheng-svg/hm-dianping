package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.ScrollResult;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.service.IBlogService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {
    @Resource
    private IUserService userService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IFollowService followService;

    /**
     * 博客分页查询
     *
     * @param current
     * @return
     */
    @Override
    public Result queryHotBlog(Integer current) {
        // 根据用户查询
        Page<Blog> page = query()
                .orderByDesc("liked")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Blog> records = page.getRecords();
        // 查询用户
        records.forEach(blog -> {
            Long userId = blog.getUserId();
            User user = userService.getById(userId);
            blog.setName(user.getNickName());
            blog.setIcon(user.getIcon());
            //是否点赞
            isBlogLike(blog);
        });
        return Result.ok(records);
    }

    /**
     * 按照id查询数据
     *
     * @param id
     * @return
     */
    @Override
    public Result queryById(Long id) {
        Blog blog = getById(id);
        if (blog == null) {
            return Result.fail("笔记不存在");
        }
        Long userId = blog.getUserId();
        User user = userService.getById(userId);
        blog.setName(user.getNickName());
        blog.setIcon(user.getIcon());
        //是否点赞
        isBlogLike(blog);
        return Result.ok(blog);
    }

    private void isBlogLike(Blog blog) {
        //获取用户id
        UserDTO user = UserHolder.getUser();

        //用户是否登录
        if (user != null) {
            //已登录，展示是否点赞
            Long userId = user.getId();
            String key = "blog:liked:" + blog.getId();
            Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());
            blog.setIsLike(BooleanUtil.isTrue(score != null));
        }
    }

    @Override
    public Result likeBlog(Long id) {
        //获取用户id
        Long userId = UserHolder.getUser().getId();
        String key = "blog:liked:" + id;
        Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());
        //用户是否点赞
        if (score == null) {
            //未点赞，可以点赞
            //数据库点赞加1
            // 修改点赞数量
            boolean success = update()
                    .setSql("liked = liked + 1").eq("id", id).update();
            //保存用户到redis中set集合
            if (success) {
                stringRedisTemplate.opsForZSet().add(key, userId.toString(), System.currentTimeMillis());
            }
            return Result.ok();
        }
        //已经点赞，取消点赞
        // 修改点赞数量
        boolean success = update()
                .setSql("liked = liked - 1").eq("id", id).update();
        if (success) {
            //将用户从点赞集合set中删除
            stringRedisTemplate.opsForSet().remove(key, userId.toString());
        }
        return Result.ok();
    }

    /**
     * 获取点赞列表
     *
     * @param id
     * @return
     */
    @Override
    public Result queryLikesBlog(Long id) {
        String key = RedisConstants.BLOG_LIKED_KEY + id;
        //获得点赞列表中的用户id
        Set<String> range = stringRedisTemplate.opsForZSet().range(key, 0, 4);
        //是否有人点赞
        if (range == null || range.isEmpty()) {
            return Result.ok("没有人点赞");
        }
        //解析用户id
        List<Long> ids = range.stream().map(Long::valueOf).collect(Collectors.toList());
        //根据用户id查询数据库
        String join = StrUtil.join(",", ids);
        List<UserDTO> userDTOs = userService.query().in("id", ids).last("order by field(id," + join + ")").list()
                .stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());
        return Result.ok(userDTOs);

    }

    /**
     * 保存博客并且给粉丝推送
     *
     * @param blog
     * @return
     */
    @Override
    public Result saveBlog(Blog blog) {
        // 获取登录用户
        UserDTO user = UserHolder.getUser();
        Long userId = user.getId();
        blog.setUserId(userId);
        // 保存探店博文
        boolean save = save(blog);
        //判断是否保存成功
        if (!save) {
            //失败
            return Result.fail("保存失败");
        }
        //获取粉丝id
        List<Follow> follows = followService.query().eq("follow_user_id", userId).list();
        if (follows != null && !follows.isEmpty()) {
            for (Follow follow : follows) {
                //推送给粉丝
                Long fanId = follow.getUserId();
                String key = RedisConstants.FEED_KEY + fanId;
                stringRedisTemplate.opsForZSet().add(key,blog.getId().toString(),System.currentTimeMillis());
            }
        }


        // 返回id
        return Result.ok(blog.getId());
    }

    @Override
    public Result queryBlogOfFollow(Long lastId, Integer offSet) {
        //获取当前用户
        Long userId = UserHolder.getUser().getId();
        //获取收件箱
        Set<ZSetOperations.TypedTuple<String>> typedTuples = stringRedisTemplate.opsForZSet()
                .reverseRangeByScoreWithScores(RedisConstants.FEED_KEY + userId, 0, lastId, offSet, 2);
        List<Long> ids=new ArrayList<>();
        
        //解析数据
        //判断是否有数据
        if (typedTuples==null||typedTuples.isEmpty()){
            return null;
        }
        Long minTime=0L;
        Integer os=1;
        for (ZSetOperations.TypedTuple<String> typedTuple : typedTuples) {
            //获取博主id
            ids.add(Long.valueOf(typedTuple.getValue()));
            long time = typedTuple.getScore().longValue();
            //获取最小时间和偏移量
            if (minTime==time){
                offSet++;
            }else {
                minTime=time;
                offSet=1;
            }
        }
        //获取博客
        String join = StrUtil.join(",", ids);
        List<Blog> blogs = query().in("id", ids).last("order by field(id," + join + ")").list();
        //处理博客
        for (Blog blog : blogs) {
            Long blogUserId = blog.getUserId();
            User user = userService.getById(blogUserId);
            blog.setName(user.getNickName());
            blog.setIcon(user.getIcon());
            //是否点赞
            isBlogLike(blog);
        }
        //封装结果
        ScrollResult result=new ScrollResult();
        result.setList(blogs);
        result.setOffset(os);
        result.setMinTime(minTime);
        return Result.ok(result);

    }
}
