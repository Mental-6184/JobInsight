package com.jobinsight.service.etl;

import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 岗位数据清洗、薪资解析、全国省市与坐标归一化、日期解析、技能与亮点抽取及幂等键生成工具
 */
public final class JobCleanUtil {

    private JobCleanUtil() {}

    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final Pattern MULTI_SPACE_PATTERN = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern SALARY_RANGE_PATTERN = Pattern.compile(
            "(\\d{1,6}(?:\\.\\d+)?)\\s*([kKwW万千]?)\\s*[-~至到]\\s*(\\d{1,6}(?:\\.\\d+)?)\\s*([kKwW万千]?)(?:\\s*(?:元)?\\s*/?\\s*(月|年))?(?:\\s*[·*×x]\\s*(\\d+(?:\\.\\d+)?)\\s*薪)?");
    private static final Pattern SINGLE_SALARY_PATTERN = Pattern.compile(
            "(\\d{1,6}(?:\\.\\d+)?)\\s*([kKwW万千])\\s*(?:\\+|以上|起|左右)?(?:\\s*/\\s*(月|年))?");
    private static final Pattern PLAIN_MONTHLY_YUAN_PATTERN = Pattern.compile(
            "(\\d{4,5})\\s*[-~至到]\\s*(\\d{4,5})\\s*(?:元)?\\s*(?:/\\s*月|每月)?");
    private static final Pattern SINGLE_YUAN_MONTHLY_PATTERN = Pattern.compile(
            "(?:月薪|薪资|底薪|税前)\\D{0,4}(\\d{4,5})\\s*(?:元)?(?:\\s*/\\s*月|以上|起|左右)?");
    private static final Pattern DAILY_SALARY_PATTERN = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(?:[-~至到]\\s*(\\d+(?:\\.\\d+)?))?\\s*(?:元)?\\s*/\\s*(?:天|日)");
    private static final Pattern JD_SALARY_HINT_PATTERN = Pattern.compile(
            "(?:薪资|月薪|年薪|年包|薪酬|综合薪资|参考薪资)[：:\\s约为]{0,4}([^\\n。；;，,]{3,28})");
    private static final Pattern FULL_DATE_PATTERN = Pattern.compile("(20\\d{2})\\s*[-/年.]\\s*(\\d{1,2})\\s*[-/月.]\\s*(\\d{1,2})");
    private static final Pattern SHORT_DATE_PATTERN = Pattern.compile("(?:^|\\D)(\\d{1,2})\\s*[-/月.]\\s*(\\d{1,2})(?:日|\\D|$)");

    public record CityMeta(String province, double lng, double lat) {}
    public record ProvinceMeta(String fullName, String shortName, String adcode, double lng, double lat) {}

    public static final Map<String, ProvinceMeta> PROVINCE_META_MAP = new LinkedHashMap<>();
    private static final Map<String, CityMeta> CITY_META_MAP = new LinkedHashMap<>();

    static {
        addProv("北京市", "北京", "110000", 116.4074, 39.9042);
        addProv("天津市", "天津", "120000", 117.2010, 39.0842);
        addProv("河北省", "河北", "130000", 114.5149, 38.0428);
        addProv("山西省", "山西", "140000", 112.5489, 37.8706);
        addProv("内蒙古自治区", "内蒙古", "150000", 111.7492, 40.8426);
        addProv("辽宁省", "辽宁", "210000", 123.4315, 41.8057);
        addProv("吉林省", "吉林", "220000", 125.3235, 43.8171);
        addProv("黑龙江省", "黑龙江", "230000", 126.6424, 45.7570);
        addProv("上海市", "上海", "310000", 121.4737, 31.2304);
        addProv("江苏省", "江苏", "320000", 118.7969, 32.0603);
        addProv("浙江省", "浙江", "330000", 120.1551, 30.2741);
        addProv("安徽省", "安徽", "340000", 117.2272, 31.8206);
        addProv("福建省", "福建", "350000", 119.2965, 26.0745);
        addProv("江西省", "江西", "360000", 115.8582, 28.6829);
        addProv("山东省", "山东", "370000", 117.1201, 36.6512);
        addProv("河南省", "河南", "410000", 113.6254, 34.7466);
        addProv("湖北省", "湖北", "420000", 114.3054, 30.5931);
        addProv("湖南省", "湖南", "430000", 112.9388, 28.2282);
        addProv("广东省", "广东", "440000", 113.2644, 23.1291);
        addProv("广西壮族自治区", "广西", "450000", 108.3661, 22.8172);
        addProv("海南省", "海南", "460000", 110.1983, 20.0440);
        addProv("重庆市", "重庆", "500000", 106.5516, 29.5630);
        addProv("四川省", "四川", "510000", 104.0668, 30.5728);
        addProv("贵州省", "贵州", "520000", 106.6302, 26.6477);
        addProv("云南省", "云南", "530000", 102.8329, 24.8801);
        addProv("西藏自治区", "西藏", "540000", 91.1721, 29.6535);
        addProv("陕西省", "陕西", "610000", 108.9398, 34.3416);
        addProv("甘肃省", "甘肃", "620000", 103.8343, 36.0611);
        addProv("青海省", "青海", "630000", 101.7782, 36.6171);
        addProv("宁夏回族自治区", "宁夏", "640000", 106.2309, 38.4872);
        addProv("新疆维吾尔自治区", "新疆", "650000", 87.6168, 43.8256);
        addProv("台湾省", "台湾", "710000", 121.5091, 25.0443);
        addProv("香港特别行政区", "香港", "810000", 114.1694, 22.3193);
        addProv("澳门特别行政区", "澳门", "820000", 113.5439, 22.1987);

        // 直辖市与港澳台
        addCity("北京", "北京市", 116.4074, 39.9042);
        addCity("上海", "上海市", 121.4737, 31.2304);
        addCity("天津", "天津市", 117.2010, 39.0842);
        addCity("重庆", "重庆市", 106.5516, 29.5630);
        addCity("香港", "香港特别行政区", 114.1694, 22.3193);
        addCity("澳门", "澳门特别行政区", 113.5439, 22.1987);
        addCity("台北", "台湾省", 121.5091, 25.0443);

        // 广东省
        addCity("深圳", "广东省", 114.0579, 22.5431);
        addCity("广州", "广东省", 113.2644, 23.1291);
        addCity("东莞", "广东省", 113.7518, 23.0207);
        addCity("佛山", "广东省", 113.1214, 23.0215);
        addCity("珠海", "广东省", 113.5767, 22.2707);
        addCity("惠州", "广东省", 114.4162, 23.1118);
        addCity("中山", "广东省", 113.3928, 22.5176);
        addCity("江门", "广东省", 113.0819, 22.5787);
        addCity("汕头", "广东省", 116.6819, 23.3541);
        addCity("湛江", "广东省", 110.3594, 21.2707);
        addCity("肇庆", "广东省", 112.4651, 23.0472);
        addCity("清远", "广东省", 113.0560, 23.6820);
        addCity("韶关", "广东省", 113.5975, 24.8104);
        addCity("茂名", "广东省", 110.9255, 21.6630);
        addCity("梅州", "广东省", 116.1222, 24.2886);
        addCity("揭阳", "广东省", 116.3728, 23.5499);
        addCity("潮州", "广东省", 116.6226, 23.6570);
        addCity("阳江", "广东省", 111.9822, 21.8580);

        // 浙江省
        addCity("杭州", "浙江省", 120.1551, 30.2741);
        addCity("宁波", "浙江省", 121.5440, 29.8683);
        addCity("温州", "浙江省", 120.6994, 27.9943);
        addCity("嘉兴", "浙江省", 120.7555, 30.7461);
        addCity("湖州", "浙江省", 120.0868, 30.8943);
        addCity("绍兴", "浙江省", 120.5802, 30.0298);
        addCity("金华", "浙江省", 119.6474, 29.0791);
        addCity("衢州", "浙江省", 118.8595, 28.9701);
        addCity("舟山", "浙江省", 122.2072, 29.9853);
        addCity("台州", "浙江省", 121.4208, 28.6564);
        addCity("丽水", "浙江省", 119.9228, 28.4676);
        addCity("义乌", "浙江省", 120.0750, 29.3068);

        // 江苏省
        addCity("南京", "江苏省", 118.7969, 32.0603);
        addCity("苏州", "江苏省", 120.5853, 31.2989);
        addCity("无锡", "江苏省", 120.3119, 31.4912);
        addCity("常州", "江苏省", 119.9741, 31.8112);
        addCity("南通", "江苏省", 120.8943, 31.9802);
        addCity("徐州", "江苏省", 117.2841, 34.2058);
        addCity("扬州", "江苏省", 119.4129, 32.3942);
        addCity("镇江", "江苏省", 119.4258, 32.1878);
        addCity("盐城", "江苏省", 120.1636, 33.3474);
        addCity("泰州", "江苏省", 119.9231, 32.4558);
        addCity("淮安", "江苏省", 119.0153, 33.6104);
        addCity("连云港", "江苏省", 119.2216, 34.5967);
        addCity("宿迁", "江苏省", 118.2752, 33.9632);
        addCity("昆山", "江苏省", 120.9807, 31.3856);

        // 河北省
        addCity("石家庄", "河北省", 114.5149, 38.0428);
        addCity("唐山", "河北省", 118.1802, 39.6309);
        addCity("保定", "河北省", 115.4648, 38.8739);
        addCity("廊坊", "河北省", 116.6838, 39.5380);
        addCity("邯郸", "河北省", 114.5390, 36.6256);
        addCity("秦皇岛", "河北省", 119.6005, 39.9354);
        addCity("沧州", "河北省", 116.8388, 38.3045);
        addCity("张家口", "河北省", 114.8875, 40.8244);
        addCity("邢台", "河北省", 114.5048, 37.0706);
        addCity("承德", "河北省", 117.9634, 40.9515);
        addCity("衡水", "河北省", 115.6702, 37.7390);
        addCity("雄安", "河北省", 115.9255, 39.0510);

        // 山西省
        addCity("太原", "山西省", 112.5489, 37.8706);
        addCity("大同", "山西省", 113.3001, 40.0768);
        addCity("长治", "山西省", 113.1163, 36.1954);
        addCity("晋城", "山西省", 112.8513, 35.4907);
        addCity("晋中", "山西省", 112.7527, 37.6870);
        addCity("运城", "山西省", 111.0070, 35.0264);
        addCity("临汾", "山西省", 111.5190, 36.0880);
        addCity("吕梁", "山西省", 111.1443, 37.5183);
        addCity("阳泉", "山西省", 113.5805, 37.8567);
        addCity("忻州", "山西省", 112.7342, 38.4167);
        addCity("朔州", "山西省", 112.4333, 39.3316);

        // 山东省
        addCity("济南", "山东省", 117.1201, 36.6512);
        addCity("青岛", "山东省", 120.3826, 36.0671);
        addCity("烟台", "山东省", 121.4479, 37.4638);
        addCity("潍坊", "山东省", 119.1618, 36.7068);
        addCity("临沂", "山东省", 118.3564, 35.1047);
        addCity("淄博", "山东省", 118.0550, 36.8135);
        addCity("威海", "山东省", 122.1204, 37.5131);
        addCity("济宁", "山东省", 116.5871, 35.4149);
        addCity("泰安", "山东省", 117.0876, 36.2003);
        addCity("东营", "山东省", 118.6747, 37.4347);
        addCity("德州", "山东省", 116.3575, 37.4341);
        addCity("聊城", "山东省", 115.9854, 36.4567);
        addCity("滨州", "山东省", 117.9707, 37.3820);
        addCity("日照", "山东省", 119.5269, 35.4164);
        addCity("枣庄", "山东省", 117.3237, 34.8105);
        addCity("菏泽", "山东省", 115.4807, 35.2338);

        // 河南省
        addCity("郑州", "河南省", 113.6254, 34.7466);
        addCity("洛阳", "河南省", 112.4540, 34.6197);
        addCity("南阳", "河南省", 112.5283, 32.9908);
        addCity("新乡", "河南省", 113.9268, 35.3030);
        addCity("开封", "河南省", 114.3076, 34.7973);
        addCity("安阳", "河南省", 114.3928, 36.0976);
        addCity("许昌", "河南省", 113.8526, 34.0355);
        addCity("平顶山", "河南省", 113.1928, 33.7662);
        addCity("焦作", "河南省", 113.2418, 35.2159);
        addCity("商丘", "河南省", 115.6564, 34.4142);
        addCity("信阳", "河南省", 114.0913, 32.1470);
        addCity("周口", "河南省", 114.6969, 33.6261);
        addCity("驻马店", "河南省", 114.0223, 33.0115);

        // 湖北省
        addCity("武汉", "湖北省", 114.3054, 30.5931);
        addCity("襄阳", "湖北省", 112.1224, 32.0090);
        addCity("宜昌", "湖北省", 111.2865, 30.6920);
        addCity("荆州", "湖北省", 112.2397, 30.3352);
        addCity("黄石", "湖北省", 115.0385, 30.1997);
        addCity("十堰", "湖北省", 110.7980, 32.6294);
        addCity("孝感", "湖北省", 113.9169, 30.9246);
        addCity("荆门", "湖北省", 112.1993, 31.0354);
        addCity("黄冈", "湖北省", 114.8723, 30.4539);
        addCity("咸宁", "湖北省", 114.3225, 29.8414);
        addCity("鄂州", "湖北省", 114.8949, 30.3919);

        // 湖南省
        addCity("长沙", "湖南省", 112.9388, 28.2282);
        addCity("株洲", "湖南省", 113.1340, 27.8274);
        addCity("湘潭", "湖南省", 112.9440, 27.8297);
        addCity("衡阳", "湖南省", 112.5720, 26.8938);
        addCity("岳阳", "湖南省", 113.1290, 29.3571);
        addCity("常德", "湖南省", 111.6985, 29.0317);
        addCity("郴州", "湖南省", 113.0147, 25.7705);
        addCity("邵阳", "湖南省", 111.4678, 27.2389);
        addCity("永州", "湖南省", 111.6134, 26.4203);

        // 安徽省
        addCity("合肥", "安徽省", 117.2272, 31.8206);
        addCity("芜湖", "安徽省", 118.4329, 31.3529);
        addCity("马鞍山", "安徽省", 118.5067, 31.6705);
        addCity("蚌埠", "安徽省", 117.3897, 32.9163);
        addCity("安庆", "安徽省", 117.0635, 30.5435);
        addCity("滁州", "安徽省", 118.3171, 32.3016);
        addCity("阜阳", "安徽省", 115.8142, 32.8901);
        addCity("六安", "安徽省", 116.5197, 31.7337);
        addCity("淮南", "安徽省", 116.9999, 32.6255);
        addCity("铜陵", "安徽省", 117.8121, 30.9454);
        addCity("宣城", "安徽省", 118.7588, 30.9407);

        // 福建省
        addCity("福州", "福建省", 119.2965, 26.0745);
        addCity("厦门", "福建省", 118.0894, 24.4798);
        addCity("泉州", "福建省", 118.6757, 24.8741);
        addCity("漳州", "福建省", 117.6471, 24.5130);
        addCity("莆田", "福建省", 119.0078, 25.4541);
        addCity("宁德", "福建省", 119.5479, 26.6656);
        addCity("龙岩", "福建省", 117.0175, 25.0751);
        addCity("三明", "福建省", 117.6387, 26.2634);
        addCity("南平", "福建省", 118.1777, 26.6418);

        // 江西省
        addCity("南昌", "江西省", 115.8582, 28.6829);
        addCity("赣州", "江西省", 114.9336, 25.8318);
        addCity("九江", "江西省", 116.0019, 29.7051);
        addCity("上饶", "江西省", 117.9434, 28.4549);
        addCity("宜春", "江西省", 114.4168, 27.8156);
        addCity("吉安", "江西省", 114.9929, 27.1138);
        addCity("抚州", "江西省", 116.3584, 27.9492);
        addCity("景德镇", "江西省", 117.1784, 29.2688);

        // 四川省
        addCity("成都", "四川省", 104.0668, 30.5728);
        addCity("绵阳", "四川省", 104.6791, 31.4675);
        addCity("宜宾", "四川省", 104.6434, 28.7518);
        addCity("德阳", "四川省", 104.3979, 31.1269);
        addCity("泸州", "四川省", 105.4423, 28.8718);
        addCity("南充", "四川省", 106.1107, 30.8378);
        addCity("乐山", "四川省", 103.7656, 29.5521);
        addCity("眉山", "四川省", 103.8485, 30.0754);
        addCity("达州", "四川省", 107.4680, 31.2096);
        addCity("自贡", "四川省", 104.7784, 29.3390);
        addCity("攀枝花", "四川省", 101.7186, 26.5823);

        // 陕西省
        addCity("西安", "陕西省", 108.9398, 34.3416);
        addCity("咸阳", "陕西省", 108.7090, 34.3296);
        addCity("宝鸡", "陕西省", 107.2375, 34.3629);
        addCity("榆林", "陕西省", 109.7346, 38.2853);
        addCity("汉中", "陕西省", 107.0233, 33.0675);
        addCity("渭南", "陕西省", 109.5098, 34.4994);
        addCity("延安", "陕西省", 109.4897, 36.5854);

        // 东北三省
        addCity("沈阳", "辽宁省", 123.4315, 41.8057);
        addCity("大连", "辽宁省", 121.6147, 38.9140);
        addCity("鞍山", "辽宁省", 122.9946, 41.1085);
        addCity("锦州", "辽宁省", 121.1270, 41.1079);
        addCity("营口", "辽宁省", 122.2354, 40.6670);
        addCity("长春", "吉林省", 125.3235, 43.8171);
        addCity("吉林", "吉林省", 126.5496, 43.8379);
        addCity("延边", "吉林省", 129.5089, 42.8913);
        addCity("哈尔滨", "黑龙江省", 126.6424, 45.7570);
        addCity("大庆", "黑龙江省", 125.1038, 46.5893);
        addCity("齐齐哈尔", "黑龙江省", 123.9182, 47.3543);
        addCity("牡丹江", "黑龙江省", 129.6332, 44.5517);

        // 西南与西北、华南其他省份
        addCity("昆明", "云南省", 102.8329, 24.8801);
        addCity("曲靖", "云南省", 103.7962, 25.4900);
        addCity("大理", "云南省", 100.2257, 25.5894);
        addCity("玉溪", "云南省", 102.5465, 24.3518);
        addCity("红河", "云南省", 103.3748, 23.3631);
        addCity("贵阳", "贵州省", 106.6302, 26.6477);
        addCity("遵义", "贵州省", 106.9273, 27.7257);
        addCity("毕节", "贵州省", 105.2915, 27.2985);
        addCity("拉萨", "西藏自治区", 91.1721, 29.6535);
        addCity("日喀则", "西藏自治区", 88.8806, 29.2669);
        addCity("昌都", "西藏自治区", 97.1720, 31.1410);
        addCity("林芝", "西藏自治区", 94.3615, 29.6491);
        addCity("山南", "西藏自治区", 91.7731, 29.2371);
        addCity("南宁", "广西壮族自治区", 108.3661, 22.8172);
        addCity("柳州", "广西壮族自治区", 109.4281, 24.3264);
        addCity("桂林", "广西壮族自治区", 110.2902, 25.2736);
        addCity("北海", "广西壮族自治区", 109.1199, 21.4813);
        addCity("玉林", "广西壮族自治区", 110.1810, 22.6545);
        addCity("海口", "海南省", 110.1983, 20.0440);
        addCity("三亚", "海南省", 109.5119, 18.2528);
        addCity("兰州", "甘肃省", 103.8343, 36.0611);
        addCity("天水", "甘肃省", 105.7249, 34.5809);
        addCity("酒泉", "甘肃省", 98.4944, 39.7325);
        addCity("西宁", "青海省", 101.7782, 36.6171);
        addCity("银川", "宁夏回族自治区", 106.2309, 38.4872);
        addCity("呼和浩特", "内蒙古自治区", 111.7492, 40.8426);
        addCity("包头", "内蒙古自治区", 109.8404, 40.6574);
        addCity("鄂尔多斯", "内蒙古自治区", 109.7813, 39.6083);
        addCity("赤峰", "内蒙古自治区", 118.8869, 42.2578);
        addCity("乌鲁木齐", "新疆维吾尔自治区", 87.6168, 43.8256);
        addCity("克拉玛依", "新疆维吾尔自治区", 84.8892, 45.5799);
        addCity("喀什", "新疆维吾尔自治区", 75.9897, 39.4704);
    }

    private static void addProv(String full, String shortName, String adcode, double lng, double lat) {
        PROVINCE_META_MAP.put(full, new ProvinceMeta(full, shortName, adcode, lng, lat));
    }

    private static void addCity(String city, String province, double lng, double lat) {
        CITY_META_MAP.put(city, new CityMeta(province, lng, lat));
    }

    private static final List<String> SKILL_DICT = List.of(
            "Java", "Spring Boot", "Spring Cloud", "MyBatis", "MySQL", "Redis", "Kafka", "RabbitMQ",
            "Python", "Django", "Flask", "FastAPI", "PyTorch", "TensorFlow", "LLM", "大模型", "RAG", "NLP",
            "Go", "Golang", "C++", "C#", "Rust", "Node.js", "TypeScript", "JavaScript",
            "Vue", "React", "Angular", "HTML", "CSS", "Docker", "Kubernetes", "Linux",
            "Git", "Nginx", "Elasticsearch", "Flink", "Spark", "Hadoop", "Hive",
            "FPGA", "嵌入式", "Verilog", "PCB", "数据分析", "机器学习", "深度学习",
            "渗透测试", "安全研发", "Web安全", "密码学", "自动化测试", "Selenium", "Playwright", "JMeter"
    );

    private static final List<String> HIGHLIGHT_DICT = List.of(
            "免笔试", "六险二金", "五险一金", "解决户口", "落户", "人才补贴",
            "双休", "周末双休", "加班少", "包吃住", "免费三餐", "员工宿舍",
            "年终奖", "股票期权", "带薪年假", "国企稳定", "事业编", "有编制", "转正机会"
    );

    public static String cleanText(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String stripped = HTML_TAG_PATTERN.matcher(raw).replaceAll(" ");
        stripped = stripped.replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">");
        stripped = MULTI_SPACE_PATTERN.matcher(stripped).replaceAll(" ");
        return stripped.replaceAll("\\n{3,}", "\n\n").trim();
    }

    public static String normalizeCompanyName(String name) {
        if (!StringUtils.hasText(name)) {
            return "";
        }
        return name.trim()
                .replaceAll("[（(].*?[)）]", "")
                .replace("有限责任公司", "")
                .replace("股份有限公司", "")
                .replace("有限公司", "")
                .replaceAll("\\s+", "")
                .toLowerCase(Locale.ROOT);
    }

    public record LocationResult(String province, String city, String rawLocation, BigDecimal lng, BigDecimal lat) {}

    public static String normalizeProvince(String rawProvince) {
        if (!StringUtils.hasText(rawProvince)) {
            return null;
        }
        String clean = rawProvince.trim();
        for (ProvinceMeta pm : PROVINCE_META_MAP.values()) {
            if (clean.equals(pm.fullName()) || clean.equals(pm.shortName()) || clean.contains(pm.shortName())) {
                return pm.fullName();
            }
        }
        return null;
    }

    public static LocationResult normalizeLocation(String rawLocation) {
        if (!StringUtils.hasText(rawLocation)) {
            return new LocationResult(null, "全国", "", null, null);
        }
        String clean = rawLocation.trim();
        for (Map.Entry<String, CityMeta> entry : CITY_META_MAP.entrySet()) {
            if (clean.contains(entry.getKey())) {
                CityMeta meta = entry.getValue();
                return new LocationResult(
                        meta.province(),
                        entry.getKey(),
                        clean,
                        BigDecimal.valueOf(meta.lng()).setScale(6, RoundingMode.HALF_UP),
                        BigDecimal.valueOf(meta.lat()).setScale(6, RoundingMode.HALF_UP)
                );
            }
        }
        String prov = normalizeProvince(clean);
        if (prov != null) {
            ProvinceMeta pm = PROVINCE_META_MAP.get(prov);
            return new LocationResult(
                    prov,
                    pm.shortName(),
                    clean,
                    BigDecimal.valueOf(pm.lng()).setScale(6, RoundingMode.HALF_UP),
                    BigDecimal.valueOf(pm.lat()).setScale(6, RoundingMode.HALF_UP)
            );
        }
        String fallbackCity = clean.split("[,，、;/\\s]+")[0];
        if (fallbackCity.length() > 32) {
            fallbackCity = fallbackCity.substring(0, 32);
        }
        return new LocationResult(null, fallbackCity, clean, null, null);
    }

    public static BigDecimal[] resolveCityCoords(String city, String province, String jitterSeed) {
        CityMeta cm = StringUtils.hasText(city) ? CITY_META_MAP.get(city.trim().replace("市", "")) : null;
        double baseLng;
        double baseLat;
        if (cm != null) {
            baseLng = cm.lng();
            baseLat = cm.lat();
        } else {
            String normProv = normalizeProvince(province);
            ProvinceMeta pm = normProv != null ? PROVINCE_META_MAP.get(normProv) : null;
            if (pm == null) {
                return null;
            }
            baseLng = pm.lng();
            baseLat = pm.lat();
        }
        double offsetLng = 0.0;
        double offsetLat = 0.0;
        if (StringUtils.hasText(jitterSeed)) {
            int hash = jitterSeed.hashCode();
            offsetLng = (((hash & 0xFF) / 255.0) - 0.5) * 0.04;
            offsetLat = ((((hash >> 8) & 0xFF) / 255.0) - 0.5) * 0.04;
        }
        return new BigDecimal[]{
                BigDecimal.valueOf(baseLng + offsetLng).setScale(6, RoundingMode.HALF_UP),
                BigDecimal.valueOf(baseLat + offsetLat).setScale(6, RoundingMode.HALF_UP)
        };
    }

    public static ProvinceMeta getProvinceMeta(String province) {
        String norm = normalizeProvince(province);
        return norm != null ? PROVINCE_META_MAP.get(norm) : null;
    }

    public static LocalDate parseFlexibleDate(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String s = raw.trim();
        if (s.matches("^\\d{10,13}$")) {
            try {
                long ts = Long.parseLong(s);
                if (ts > 1_000_000_000_000L) ts /= 1000L;
                return Instant.ofEpochSecond(ts).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
            } catch (Exception ignored) {
                return null;
            }
        }
        Matcher m = FULL_DATE_PATTERN.matcher(s);
        if (m.find()) {
            try {
                return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            } catch (Exception ignored) {
                return null;
            }
        }
        Matcher m2 = SHORT_DATE_PATTERN.matcher(s);
        if (m2.find()) {
            try {
                int month = Integer.parseInt(m2.group(1));
                int day = Integer.parseInt(m2.group(2));
                if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                    int year = month >= 8 ? 2026 : 2027;
                    return LocalDate.of(year, month, day);
                }
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    public static String extractHighlights(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        Set<String> found = new LinkedHashSet<>();
        for (String h : HIGHLIGHT_DICT) {
            if (text.contains(h)) {
                found.add(h);
            }
        }
        return String.join(",", found);
    }

    public record SalaryResult(Integer minMonthly, Integer maxMonthly, String period,
                               BigDecimal months, String parseStatus) {}

    public static SalaryResult parseSalaryFromFallback(String salaryRaw, String jdClean, String highlights) {
        SalaryResult primary = parseSalary(salaryRaw);
        if (!"UNKNOWN".equals(primary.parseStatus())) {
            return primary;
        }
        String[] sources = new String[]{jdClean, highlights};
        for (String src : sources) {
            if (!StringUtils.hasText(src)) continue;
            Matcher hint = JD_SALARY_HINT_PATTERN.matcher(src);
            while (hint.find()) {
                SalaryResult candidate = parseSalary(hint.group(1));
                if ("PARSED".equals(candidate.parseStatus()) || "DAILY".equals(candidate.parseStatus())) {
                    return candidate;
                }
            }
            Matcher inlineRange = SALARY_RANGE_PATTERN.matcher(src);
            while (inlineRange.find()) {
                String token = inlineRange.group(0);
                // 避免把 "2024-2025" 或 "3-5年" 误判为薪资
                if (token.matches(".*[kKwW万千].*") || token.contains("薪")) {
                    SalaryResult candidate = parseSalary(token);
                    if ("PARSED".equals(candidate.parseStatus())
                            && candidate.minMonthly() != null && candidate.minMonthly() >= 2500
                            && candidate.maxMonthly() != null && candidate.maxMonthly() <= 150000) {
                        return candidate;
                    }
                }
            }
        }
        return primary;
    }

    private static String normalizeSalaryText(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            // 全角 ASCII 转半角
            if (ch >= 0xFF01 && ch <= 0xFF5E) {
                ch = (char) (ch - 0xFEE0);
            } else if (ch == '\u3000') {
                ch = ' ';
            } else if (ch == '—' || ch == '–' || ch == '－' || ch == '～' || ch == '－' || ch == '─') {
                ch = '-';
            }
            sb.append(ch);
        }
        return sb.toString()
                .replace(",", "")
                .replace("元/月", "/月")
                .replace("元/年", "/年")
                .replace("每月", "/月")
                .replace("每年", "/年")
                .replace("RMB", "")
                .replace("￥", "")
                .replace("¥", "")
                .trim();
    }

    public static SalaryResult parseSalary(String salaryRaw) {
        if (!StringUtils.hasText(salaryRaw)) {
            return new SalaryResult(null, null, "MONTH", BigDecimal.valueOf(12.0), "UNKNOWN");
        }
        String s = normalizeSalaryText(salaryRaw);
        if (s.contains("面议") || s.contains("保密") || s.contains("待定") || s.contains("详谈")) {
            return new SalaryResult(null, null, "MONTH", BigDecimal.valueOf(12.0), "NEGOTIABLE");
        }
        Matcher daily = DAILY_SALARY_PATTERN.matcher(s);
        if (daily.find()) {
            return new SalaryResult(null, null, "DAY", BigDecimal.valueOf(12.0), "DAILY");
        }
        boolean explicitAnnual = s.contains("年薪") || s.contains("年包") || s.contains("/年");
        boolean explicitMonthly = s.contains("月薪") || s.contains("/月");

        Matcher m = SALARY_RANGE_PATTERN.matcher(s);
        if (m.find()) {
            String u1 = m.group(2);
            String u2 = m.group(4);
            // 至少一端含单位，或数字像月薪元区间（>=1000），避免误把 "1-3年" / "2025-2026" 当薪资
            double rawLow = Double.parseDouble(m.group(1));
            double rawHigh = Double.parseDouble(m.group(3));
            boolean hasUnit = StringUtils.hasText(u1) || StringUtils.hasText(u2);
            if (hasUnit || (rawLow >= 1500 && rawHigh <= 120000)) {
                String effectiveUnit = StringUtils.hasText(u2) ? u2 : u1;
                String unitLow = StringUtils.hasText(u1) ? u1 : effectiveUnit;
                String unitPeriod = m.group(5);
                boolean isAnnual = explicitAnnual || "年".equals(unitPeriod)
                        || (!explicitMonthly && ("万".equals(effectiveUnit) || "w".equalsIgnoreCase(effectiveUnit)) && rawHigh >= 5);
                double low = toMonthlyYuan(rawLow, unitLow, isAnnual);
                double high = toMonthlyYuan(rawHigh, effectiveUnit, isAnnual);
                BigDecimal months = BigDecimal.valueOf(12.0);
                if (StringUtils.hasText(m.group(6))) {
                    months = new BigDecimal(m.group(6));
                    if (!isAnnual && months.compareTo(BigDecimal.valueOf(12)) > 0 && months.compareTo(BigDecimal.valueOf(30)) <= 0) {
                        low = low * months.doubleValue() / 12.0;
                        high = high * months.doubleValue() / 12.0;
                    }
                }
                if (low > high) {
                    double tmp = low;
                    low = high;
                    high = tmp;
                }
                if (high >= 1500 && high <= 200000) {
                    return new SalaryResult((int) Math.round(low), (int) Math.round(high), isAnnual ? "YEAR" : "MONTH", months, "PARSED");
                }
            }
        }
        Matcher yuanRange = PLAIN_MONTHLY_YUAN_PATTERN.matcher(s);
        if (yuanRange.find()) {
            int low = Integer.parseInt(yuanRange.group(1));
            int high = Integer.parseInt(yuanRange.group(2));
            if (low > high) {
                int tmp = low;
                low = high;
                high = tmp;
            }
            if (low >= 1500 && high <= 80000 && !explicitAnnual) {
                return new SalaryResult(low, high, "MONTH", BigDecimal.valueOf(12.0), "PARSED");
            }
        }
        Matcher single = SINGLE_SALARY_PATTERN.matcher(s);
        if (single.find()) {
            double val = Double.parseDouble(single.group(1));
            String unit = single.group(2);
            String unitPeriod = single.group(3);
            boolean isAnnual = explicitAnnual || "年".equals(unitPeriod)
                    || (!explicitMonthly && ("万".equals(unit) || "w".equalsIgnoreCase(unit)) && val >= 5);
            double monthly = toMonthlyYuan(val, unit, isAnnual);
            int rounded = (int) Math.round(monthly);
            if (rounded >= 1500 && rounded <= 200000) {
                return new SalaryResult(rounded, rounded, isAnnual ? "YEAR" : "MONTH", BigDecimal.valueOf(12.0), "PARSED");
            }
        }
        Matcher singleYuan = SINGLE_YUAN_MONTHLY_PATTERN.matcher(s);
        if (singleYuan.find()) {
            int val = Integer.parseInt(singleYuan.group(1));
            if (val >= 1500 && val <= 80000) {
                return new SalaryResult(val, val, "MONTH", BigDecimal.valueOf(12.0), "PARSED");
            }
        }
        return new SalaryResult(null, null, "MONTH", BigDecimal.valueOf(12.0), "UNKNOWN");
    }

    private static double toMonthlyYuan(double val, String unit, boolean isAnnual) {
        double amount;
        if ("k".equalsIgnoreCase(unit) || "千".equals(unit)) {
            amount = val * 1000;
        } else if ("w".equalsIgnoreCase(unit) || "万".equals(unit)) {
            amount = val * 10000;
        } else {
            amount = val < 100 ? val * 1000 : val;
        }
        return isAnnual ? amount / 12.0 : amount;
    }

    public static List<String> extractSkillsRuleBased(String title, String jdClean) {
        String combined = ((title == null ? "" : title) + " " + (jdClean == null ? "" : jdClean))
                .toLowerCase(Locale.ROOT);
        Set<String> matched = new LinkedHashSet<>();
        for (String skill : SKILL_DICT) {
            String lower = skill.toLowerCase(Locale.ROOT);
            if (lower.equals("c++")) {
                if (combined.contains("c++")) matched.add(skill);
            } else if (lower.equals("go")) {
                if (combined.matches(".*\\bgo\\b.*") || combined.contains("golang")) matched.add("Go");
            } else if (combined.contains(lower)) {
                matched.add(skill);
            }
        }
        return new ArrayList<>(matched);
    }

    public static String buildIdempotentKey(String sourceType, String sourceJobId,
                                            String normalizedCompany, String title,
                                            String city, String batch) {
        // 统一使用业务指纹去重，避免同一岗位在双飞书表或其他多数据源中因 sourceJobId 不同而重复入库
        String normTitle = title == null ? "" : title.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        String raw = String.join("|",
                safeLower(normalizedCompany),
                normTitle,
                safeLower(city),
                safeLower(batch));
        if (StringUtils.hasText(normalizedCompany) && StringUtils.hasText(normTitle)) {
            return md5Hex(raw);
        }
        if (StringUtils.hasText(sourceType) && StringUtils.hasText(sourceJobId)) {
            return md5Hex(sourceType.trim() + "::" + sourceJobId.trim());
        }
        return md5Hex(raw);
    }

    public static String md5Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(Objects.hashCode(input));
        }
    }

    private static String safeLower(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}
