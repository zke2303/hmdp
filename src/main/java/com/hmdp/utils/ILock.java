package com.hmdp.utils;

public interface ILock {

    /**
     * **尝试获取锁**
     *
     * <p>使用`setnx`命令尝试在Redis中设置一个带有唯一ID的键，只有当键不存在时才设置成功。</p>
     * <p>同时，为这个键设置一个过期时间（TTL），以防止因程序异常导致锁无法被释放而造成死锁。</p>
     *
     * @param timeOut 锁的过期时间，单位为秒。
     * @return 如果成功获取到锁，返回一个用于解锁的唯一ID（UUID）；否则返回`null`。
     */
    public String tryLock(Long timeOut);


    /**
     * **释放锁**
     *
     * <p>该方法会先从Redis中获取锁的值，并与当前线程的UUID进行比对，以防止误删其他线程的锁。</p>
     * <p>如果值匹配，则删除对应的键，完成解锁操作。</p>
     *
     * @param value 获取锁时返回的唯一ID（UUID）
     */
    public void unLock(String value);
}
