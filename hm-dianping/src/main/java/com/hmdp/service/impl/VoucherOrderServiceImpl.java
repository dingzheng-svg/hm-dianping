package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherOrderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisWorker;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.AopContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PostConstruct;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {
    @Autowired
    private ISeckillVoucherService voucherService;
    @Autowired
    private RedisWorker redisWorker;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private RedissonClient redissonClient;
    //创建lua脚本
    public static final DefaultRedisScript<Long> SECKILL_SCRIPT;
    static {
        SECKILL_SCRIPT=new DefaultRedisScript<>();
        SECKILL_SCRIPT.setLocation(new ClassPathResource("seckill.lua"));
        SECKILL_SCRIPT.setResultType(Long.class);
    }
    private static final ExecutorService SECKILL_ORDER_EXECUTOR= Executors.newSingleThreadExecutor();
    private IVoucherOrderService proxy;
    private static final String queueName="stream.orders";
    @PostConstruct
    public void init(){
        //提交任务
        SECKILL_ORDER_EXECUTOR.submit(new VoucherOrderHandler());
    }
    private class VoucherOrderHandler implements Runnable{

        @Override
        public void run() {
            while (true) {
                try {
                    //获取消息队列中的订单信息
                    List<MapRecord<String, Object, Object>> read = stringRedisTemplate.opsForStream().read(
                            Consumer.from("g1", "c1"),
                            StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)),
                            StreamOffset.create(queueName, ReadOffset.lastConsumed())
                    );
                    //判断消息是否获取成功
                    if (read==null || read.isEmpty()){
                        //获取失败，重新读取

                        continue;
                    }
                    //解析订单信息
                    MapRecord<String, Object, Object> mapRecord = read.get(0);
                    VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(mapRecord.getValue(), new VoucherOrder(), true);
                    //下单
                    handleVoucherOrder(voucherOrder);
                    //sack,确认消息
                    stringRedisTemplate.opsForStream().acknowledge(queueName,"g1",mapRecord.getId());
                } catch (Exception e) {
                    log.error("处理订单异常",e);
                    handlePendingList();
                }
            }
        }
    }

    private void handlePendingList() {
        while (true) {
            try {
                //获取pending-list中的订单信息
                List<MapRecord<String, Object, Object>> read = stringRedisTemplate.opsForStream().read(
                        Consumer.from("g1", "c1"),
                        StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)),
                        StreamOffset.create(queueName, ReadOffset.from("0"))
                );
                //判断消息是否获取成功
                if (read==null || read.isEmpty()){
                    //获取失败，重新读取
                    break;
                }
                //解析订单信息
                MapRecord<String, Object, Object> mapRecord = read.get(0);
                VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(mapRecord.getValue(), new VoucherOrder(), true);
                //下单
                handleVoucherOrder(voucherOrder);
                //sack,确认消息
                stringRedisTemplate.opsForStream().acknowledge(queueName,"g1",mapRecord.getId());
            } catch (Exception e) {
                log.error("处理订单异常",e);
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
            }
        }
    }
/*    public BlockingQueue<VoucherOrder> orderTasks=new ArrayBlockingQueue<>(1024*1024);
    private class VoucherOrderHandler implements Runnable{

        @Override
        public void run() {
            while (true) {
                try {
                    //获取队列中的订单信息
                    VoucherOrder voucherOrder = orderTasks.take();
                    //创建订单
                    handleVoucherOrder(voucherOrder);
                } catch (Exception e) {
                    log.error("处理订单异常",e);
                }
            }
        }
    }*/

    private void handleVoucherOrder(VoucherOrder voucherOrder) {
        RLock lock = redissonClient.getLock("lock:order:" + voucherOrder.getVoucherId());
        //获取锁
        boolean success = lock.tryLock();
        if(!success){
            //获取失败
            log.error("获取锁失败");
            return ;
        }
        try {
            //新增订单
            proxy.creatVoucherOrder(voucherOrder);
        } finally {
            lock.unlock();
        }



    }


    /**
     * 秒杀卷下单
     *
     * @param voucherId
     * @return
     */
    @Override
    public Result seckillVoucher(Long voucherId) {
        //获取用户
        Long userId = UserHolder.getUser().getId();
        //获取订单id
        long orderId=redisWorker.nextId("order");
        //执行lua脚本

        Long result = stringRedisTemplate.execute(
                SECKILL_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                userId.toString(),
                String.valueOf(orderId)
        );
        int r=result.intValue();
        //判断是否符合下单条件
        if (r!=0){
            return Result.fail(result==1?"库存不足":"请勿重复下单");
        }


        //获取动态代理对象
        proxy = (IVoucherOrderService)AopContext.currentProxy();


        return Result.ok(orderId);
    }

/*    @Override
    public Result seckillVoucher(Long voucherOrder) {
        //查询优惠卷信息
        SeckillVoucher sv = voucherService.getById(voucherOrder);
        if (sv==null){
            return Result.fail("优惠卷不存在");
        }

        //判断是否开始秒杀
        if (sv.getBeginTime().isAfter(LocalDateTime.now())){
            return Result.fail("秒杀尚未开始");
        }
        if (sv.getEndTime().isBefore(LocalDateTime.now())){
            return Result.fail("秒杀已经结束");
        }

        //判断库存是否充足
        if (sv.getStock()<1){
            return Result.fail("库存不足");
        }


        Long userId = UserHolder.getUser().getId();
//        SimpleRedisLock lock = new SimpleRedisLock("order:"+userId,stringRedisTemplate);
        RLock lock = redissonClient.getLock("lock:order:" + userId);
        //获取锁
        boolean success = lock.tryLock();
        if(!success){
            //获取失败
            return Result.fail("请勿重复下单");
        }

        try {
            IVoucherOrderService proxy = (IVoucherOrderService)AopContext.currentProxy();
            return proxy.creatVoucherOrder(voucherOrder);
        } finally {
            lock.unlock();
        }


    }*/
    @Transactional
    public void creatVoucherOrder(VoucherOrder voucherOrder){

        log.info("秒杀卷信息：{}",voucherOrder);
        //查询用户是否下过单
        int count = query().eq("user_id", voucherOrder.getUserId()).eq("voucher_id", voucherOrder.getVoucherId()).count();
        if (count>0){
            //已下过单
            log.error("请勿重复下单");
            return ;
        }
        //扣减库存
        boolean success = voucherService.update()
                .setSql("stock = stock - 1")
                .eq("voucher_id", voucherOrder.getVoucherId()).gt("stock",0)
                .update();
        //扣减失败
        if (!success){
            log.error("库存不足");
            return;
        }
        save(voucherOrder);

    }
}
