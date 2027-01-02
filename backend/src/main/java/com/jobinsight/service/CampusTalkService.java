package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.CampusTalk;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.CampusTalkMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CampusTalkService {

    private final CampusTalkMapper mapper;

    public List<CampusTalk> listPublic() {
        return mapper.selectList(new LambdaQueryWrapper<CampusTalk>()
                .eq(CampusTalk::getStatus, "PUBLISHED")
                .orderByAsc(CampusTalk::getEventDate)
                .orderByAsc(CampusTalk::getStartTime));
    }

    public List<CampusTalk> listAdmin() {
        return mapper.selectList(new LambdaQueryWrapper<CampusTalk>()
                .orderByDesc(CampusTalk::getEventDate)
                .orderByDesc(CampusTalk::getId));
    }

    public CampusTalk create(Long adminId, CampusTalk req) {
        if (!StringUtils.hasText(req.getTitle()) || !StringUtils.hasText(req.getOrganizer()) || !StringUtils.hasText(req.getEventDate())) {
            throw new BusinessException("请填写宣讲/双选会主题、主办方与日期");
        }
        CampusTalk talk = new CampusTalk();
        talk.setTitle(req.getTitle().trim());
        talk.setOrganizer(req.getOrganizer().trim());
        talk.setEventDate(normalizeEventDate(req.getEventDate()));
        talk.setStartTime(StringUtils.hasText(req.getStartTime()) ? req.getStartTime().trim() : "19:00");
        talk.setEndTime(StringUtils.hasText(req.getEndTime()) ? req.getEndTime().trim() : "20:30");
        talk.setMode(StringUtils.hasText(req.getMode()) ? req.getMode().trim() : "线上宣讲");
        talk.setLocation(req.getLocation() != null ? req.getLocation().trim() : "");
        talk.setLink(StringUtils.hasText(req.getLink()) ? req.getLink().trim() : null);
        talk.setStatus(StringUtils.hasText(req.getStatus()) ? req.getStatus().trim().toUpperCase() : "PUBLISHED");
        talk.setIsOfficial(1);
        talk.setCreatedBy(adminId);
        mapper.insert(talk);
        return talk;
    }

    public CampusTalk update(Long id, CampusTalk req) {
        CampusTalk existing = mapper.selectById(id);
        if (existing == null) {
            throw new BusinessException("宣讲日程不存在");
        }
        if (StringUtils.hasText(req.getTitle())) existing.setTitle(req.getTitle().trim());
        if (StringUtils.hasText(req.getOrganizer())) existing.setOrganizer(req.getOrganizer().trim());
        if (StringUtils.hasText(req.getEventDate())) existing.setEventDate(normalizeEventDate(req.getEventDate()));
        if (StringUtils.hasText(req.getStartTime())) existing.setStartTime(req.getStartTime().trim());
        if (StringUtils.hasText(req.getEndTime())) existing.setEndTime(req.getEndTime().trim());
        if (StringUtils.hasText(req.getMode())) existing.setMode(req.getMode().trim());
        if (req.getLocation() != null) existing.setLocation(req.getLocation().trim());
        if (req.getLink() != null) existing.setLink(StringUtils.hasText(req.getLink()) ? req.getLink().trim() : null);
        if (StringUtils.hasText(req.getStatus())) existing.setStatus(req.getStatus().trim().toUpperCase());
        mapper.updateById(existing);
        return existing;
    }

    public void delete(Long id) {
        mapper.deleteById(id);
    }

    private String normalizeEventDate(String raw) {
        String trimmed = raw == null ? "" : raw.trim().replace("/", "-");
        try {
            return LocalDate.parse(trimmed).toString();
        } catch (DateTimeParseException e) {
            throw new BusinessException("宣讲日期格式需为 YYYY-MM-DD");
        }
    }
}
