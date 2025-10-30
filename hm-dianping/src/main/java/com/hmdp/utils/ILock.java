package com.hmdp.utils;

public interface ILock {
    /**
     * 尝试获取锁
     * @param timeoutSec
     * @return
     */
    public boolean tryLock(long timeoutSec);

    public void unlock();
}
