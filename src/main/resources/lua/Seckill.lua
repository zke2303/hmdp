-- 参数
-- 优惠卷id
local voucherId = ARGV[1]
-- 用户id
local userId = ARGV[2]
-- 订单id
local orderId = ARGV[3]
---- key
-- 库存key
local stockKey = 'seckill:stock:' .. voucherId
-- 订单key
local orderKey = 'seckill:order:' .. voucherId


-- 判断库存是否充足
if(tonumber(redis.call('get', stockKey)) <= 0) then
    -- 库存不足
    return 1
end

-- 判断用户是否下过单
if (redis.call('sismember', orderKey, userId)) then
    -- 用户已经下过单了，返回2
    return 2
end

-- 用户下单， 扣减库存、将用户id存入set中
-- 扣减库存
redis.call('INCRBY', stockKey, -1)
-- 保存用户下单记录
redis.call('SADD', orderKey, userId)

-- 将userId, orderId, voucherId保存到消息队列中
redis.call('XADD', 'stream.orders', '*', 'userId', userId, 'voucherId', voucherId, 'orderId', orderId)
return 0
