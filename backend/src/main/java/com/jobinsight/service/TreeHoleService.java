package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.common.PageResult;
import com.jobinsight.entity.SensitiveWord;
import com.jobinsight.entity.TreeHoleNote;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.SensitiveWordMapper;
import com.jobinsight.mapper.TreeHoleNoteMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class TreeHoleService {

    private final TreeHoleNoteMapper noteMapper;
    private final SensitiveWordMapper sensitiveWordMapper;

    private static final Set<String> ALLOWED_MOODS = Set.of("暖心", "迷茫", "疲惫", "开心", "晚安");
    private static final Set<String> ALLOWED_COLORS = Set.of("#fffdf8", "#fdf3ed", "#eef5f3", "#f3f1fa");
    private static final List<String> ANON_ALIASES = List.of(
            "晚风旅人", "夜归猫", "窗边读书人", "街角咖啡师", "熬夜小星星",
            "落日收集家", "安静写字员", "旧唱片店员", "路灯下的猫", "晨光早行人"
    );

    public record QuoteItem(String text, String author, String tag) {}

    private static final List<QuoteItem> DAILY_QUOTES = List.of(
            new QuoteItem("慢慢来，诚实的努力不会因为晚一点被看见就失去重量。", "职析日签", "温柔"),
            new QuoteItem("今天已经很辛苦了，剩下的焦虑，不妨留给明天的太阳和早饭。", "晚风笔记", "晚安"),
            new QuoteItem("没有哪一条路是白走的，你停下来喘口气的时刻也在蓄力。", "纸页微光", "陪伴"),
            new QuoteItem("允许自己偶尔不想上进，只想听雨、喝热饮、早点睡。", "匿名书店", "治愈"),
            new QuoteItem("真正适合你的位置，不会要求你每天都把自己绷到快断掉。", "职析日签", "清醒"),
            new QuoteItem("把今天能做的一件小事做好，就已经赢过了昨天叹气的自己。", "晨雾信笺", "鼓励"),
            new QuoteItem("迷茫其实很正常，说明你认真地想过，不想随便凑合。", "夜航灯塔", "共鸣"),
            new QuoteItem("别用别人的第 50 页，来嘲笑自己刚刚翻开的第 1 页。", "旧书摊", "成长"),
            new QuoteItem("如果今天只完成了一半计划，记得也给自己鼓个掌。", "晚风笔记", "温柔"),
            new QuoteItem("风很大的夜晚，记得把窗关好，把心里的话写下来。", "深夜树洞", "晚安"),
            new QuoteItem("你不是落后了，你只是在按自己的时区认真生活。", "纸页微光", "治愈"),
            new QuoteItem("先好好吃饭、好好睡觉，很多看似无解的事会慢慢松开。", "匿名书店", "日常"),
            new QuoteItem("世界很吵，但耳机里和这一方纸页里，永远可以慢半拍。", "黑胶角落", "安静"),
            new QuoteItem("每一次投递后的等待都很难熬，可你还是勇敢地递出了那份认真。", "职析日签", "陪伴"),
            new QuoteItem("哪怕今天什么大成就都没有，平安顺利地度过就很了不起。", "晨雾信笺", "小确幸"),
            new QuoteItem("把烦恼拆成今天的一杯温水和今晚的一觉好梦。", "晚风笔记", "放松"),
            new QuoteItem("愿你被世界温柔以待，也愿你先学会温柔对待自己。", "深夜树洞", "暖心"),
            new QuoteItem("星光不会催促任何人赶路，它只是安静地亮在那里。", "夜航灯塔", "晚安")
    );

    public Map<String, Object> getDailyQuote(boolean random) {
        LocalDate today = LocalDate.now();
        int idx = random
                ? ThreadLocalRandom.current().nextInt(DAILY_QUOTES.size())
                : Math.floorMod(today.getDayOfYear() + today.getYear(), DAILY_QUOTES.size());
        QuoteItem q = DAILY_QUOTES.get(idx);
        return Map.of(
                "date", today.toString(),
                "text", q.text(),
                "author", q.author(),
                "tag", q.tag(),
                "index", idx
        );
    }

    public PageResult<TreeHoleNote> listNotes(String mood, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(40, Math.max(1, size));
        LambdaQueryWrapper<TreeHoleNote> qw = new LambdaQueryWrapper<TreeHoleNote>()
                .eq(TreeHoleNote::getStatus, 1)
                .orderByDesc(TreeHoleNote::getPinned)
                .orderByDesc(TreeHoleNote::getCreatedAt)
                .orderByDesc(TreeHoleNote::getId);
        if (StringUtils.hasText(mood) && ALLOWED_MOODS.contains(mood.trim())) {
            qw.eq(TreeHoleNote::getMood, mood.trim());
        }
        Page<TreeHoleNote> result = noteMapper.selectPage(new Page<>(safePage, safeSize), qw);
        return PageResult.of(result);
    }

    public TreeHoleNote createNote(String content, String mood, String paperColor, String nickname, Long userId) {
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw new BusinessException(400, "先写下一句话再投进树洞吧");
        }
        if (text.length() > 240) {
            throw new BusinessException(400, "便签内容请控制在 240 字以内");
        }
        checkSensitiveWords(text);

        String safeMood = (mood != null && ALLOWED_MOODS.contains(mood.trim())) ? mood.trim() : "暖心";
        String safeColor = (paperColor != null && ALLOWED_COLORS.contains(paperColor.trim().toLowerCase()))
                ? paperColor.trim().toLowerCase()
                : "#fffdf8";
        String safeNick = StringUtils.hasText(nickname) ? nickname.trim() : "";
        if (safeNick.length() > 20) {
            safeNick = safeNick.substring(0, 20);
        }
        if (safeNick.isEmpty()) {
            safeNick = ANON_ALIASES.get(ThreadLocalRandom.current().nextInt(ANON_ALIASES.size()));
        } else {
            checkSensitiveWords(safeNick);
        }

        TreeHoleNote note = new TreeHoleNote();
        note.setContent(text);
        note.setMood(safeMood);
        note.setPaperColor(safeColor);
        note.setNickname(safeNick);
        note.setUserId(userId);
        note.setHugCount(0);
        note.setEmpathyCount(0);
        note.setPinned(0);
        note.setStatus(1);
        note.setCreatedAt(LocalDateTime.now());
        noteMapper.insert(note);
        return note;
    }

    public TreeHoleNote react(Long id, String type) {
        TreeHoleNote exists = noteMapper.selectById(id);
        if (exists == null || !Integer.valueOf(1).equals(exists.getStatus())) {
            throw new BusinessException(404, "这条便签已经悄悄飞走了");
        }
        if ("empathy".equalsIgnoreCase(type)) {
            noteMapper.incrementEmpathy(id);
        } else {
            noteMapper.incrementHug(id);
        }
        return noteMapper.selectById(id);
    }

    public void deleteNote(Long id) {
        TreeHoleNote exists = noteMapper.selectById(id);
        if (exists == null) {
            throw new BusinessException(404, "便签不存在");
        }
        noteMapper.deleteById(id);
    }

    private void checkSensitiveWords(String text) {
        List<SensitiveWord> words = sensitiveWordMapper.selectList(
                new LambdaQueryWrapper<SensitiveWord>().eq(SensitiveWord::getEnabled, 1));
        if (words == null || words.isEmpty()) {
            return;
        }
        String lower = text.toLowerCase();
        for (SensitiveWord sw : words) {
            if (StringUtils.hasText(sw.getWord()) && lower.contains(sw.getWord().trim().toLowerCase())) {
                throw new BusinessException(400, "内容包含不适宜词汇，请换一种温柔的表达方式");
            }
        }
    }
}
