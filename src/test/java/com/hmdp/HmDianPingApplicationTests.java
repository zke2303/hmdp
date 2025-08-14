package com.hmdp;

import com.hmdp.entity.Shop;
import com.hmdp.service.IShopService;
import com.hmdp.utils.RedisConstants;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;


@SpringBootTest
class HmDianPingApplicationTests {

    @Resource
    private IShopService shopService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;


    @Test
    void saveShop() {
        Long shopId = 1L;
        shopId.toString();
    }

    @Test
    void testDate(){
        LocalDateTime date = LocalDateTime.now();
        System.out.println(date);
        System.out.println(date.getDayOfMonth());
    }


    @Test
    void inputShopGeolocation(){
        List<Shop> shops = shopService.list();
        // 按照店铺类型进行分组
        Map<Long, List<Shop>> map = shops.stream().collect(Collectors.groupingBy(Shop::getTypeId));
        // 按组写入redis中，可以比循环写入效率高
        for (Map.Entry<Long, List<Shop>> entry : map.entrySet()) {
            // 获取店铺的类型id
            Long typeId = entry.getKey();
            String key = RedisConstants.SHOP_GEO_KEY + typeId;

            // 获取这个店铺类型中的所有店铺信息
            List<Shop> values = entry.getValue();

            List<RedisGeoCommands.GeoLocation<String>> locations = new ArrayList<>(values.size());

            // 封装成 RedisGeoCommands.GeoLocation<String> 对象，并添加到 locations 中
            for (Shop value : values) {
                locations.add(new RedisGeoCommands.GeoLocation<>(value.getId().toString(),
                        new Point(value.getX(), value.getY())));
            }
            stringRedisTemplate.opsForGeo().add(key, locations);
        }




    }
}
