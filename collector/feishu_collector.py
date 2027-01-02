"""
JobInsight 飞书多维表格深度采集与招聘链接内容抽取引擎（Python 3.11+ / Playwright / BeautifulSoup）
功能：
1. 无头浏览器网络层拦截 Feishu Bitable JSON 响应 + 多子表切换 + 虚拟滚动翻页，完整提取字段元数据、超链接 URL、日期时间戳与枚举选项。
2. 支持按起始发布日期筛选（默认 --since 2026-10-01，精准录入今年 10 月以来的全部招聘信息）。
3. 支持并发抓取微信公众号推文 / 事业单位公告 / 企业官网链接正文并结构化提取 JD、专业要求、截止时间、内推码与亮点标签。
4. 支持 --extract-url <url> 单链接抽取模式，供 Java 后端在静态抓取受限（SPA 动态页面）时按需调用。
"""
import argparse
import base64
import csv
import gzip
import hashlib
import json
import os
import re
import socket
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, date
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple
from urllib.parse import urlparse

import requests
from bs4 import BeautifulSoup

# 确保 Windows 终端 UTF-8 输出不乱码
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

CSV_HEADERS = [
    "企业名称", "岗位名称", "岗位类别", "招聘类型", "校招批次", "面向届别",
    "工作城市", "薪资待遇", "学历要求", "专业要求", "招聘人数",
    "所属行业", "企业性质", "发布日期", "截止时间", "内推码", "投递方式",
    "亮点标签", "技能标签", "岗位JD", "投递链接", "公告原文链接",
    "链接抓取状态", "来源ID", "来源链接"
]

DEFAULT_FEISHU_URLS = [
    "https://kcnrqqpruo3a.feishu.cn/base/Hmiibiihoav4SXs56Ufc6DkEnxq?from=from_copylink",
    "https://lcnupt5v0egz.feishu.cn/base/V24sbhVkCaJyhJs2zLWcQJNrnec?from=from_copylink",
]

HTTP_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    ),
    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.8",
}

HIGHLIGHT_KEYWORDS = [
    "免笔试", "六险二金", "五险一金", "解决户口", "落户", "人才补贴",
    "双休", "周末双休", "加班少", "包吃住", "免费三餐", "员工宿舍",
    "年终奖", "股票期权", "带薪年假", "央企", "国企稳定", "事业编", "有编制", "转正机会"
]

SKILL_KEYWORDS = [
    "Java", "Spring Boot", "Spring Cloud", "MyBatis", "MySQL", "Redis", "Kafka",
    "Python", "PyTorch", "TensorFlow", "LLM", "大模型", "RAG", "NLP", "CV",
    "Go", "Golang", "C++", "C#", "Rust", "Node.js", "TypeScript", "JavaScript",
    "Vue", "React", "Docker", "Kubernetes", "Linux", "Git", "SQL", "FPGA",
    "嵌入式", "Verilog", "PCB", "数据分析", "机器学习", "深度学习", "网络安全", "渗透测试"
]


def clean_text(raw: Optional[str]) -> str:
    if not raw:
        return ""
    text = re.sub(r"\r\n?", "\n", str(raw))
    text = re.sub(r"[ \t\u00a0]+", " ", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def parse_flexible_date(val: Any) -> Optional[date]:
    if val is None or val == "":
        return None
    if isinstance(val, (int, float)):
        ts = float(val)
        if ts > 1e12:
            ts /= 1000.0
        if 1577836800 <= ts <= 2051222400:  # 2020-01-01 ~ 2035-01-01
            return datetime.fromtimestamp(ts).date()
        return None
    s = str(val).strip()
    if not s:
        return None
    if re.fullmatch(r"\d{10,13}", s):
        return parse_flexible_date(int(s))
    m = re.search(r"(20\d{2})\s*[-/年.]\s*(\d{1,2})\s*[-/月.]\s*(\d{1,2})", s)
    if m:
        try:
            return date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
        except ValueError:
            return None
    m2 = re.search(r"(?:^|\D)(\d{1,2})\s*[-/月.]\s*(\d{1,2})(?:日|\D|$)", s)
    if m2:
        month, day = int(m2.group(1)), int(m2.group(2))
        if 1 <= month <= 12 and 1 <= day <= 31:
            yr = 2026 if month >= 8 else 2027
            try:
                return date(yr, month, day)
            except ValueError:
                return None
    return None


def extract_highlights(text: str) -> str:
    if not text:
        return ""
    found = [kw for kw in HIGHLIGHT_KEYWORDS if kw in text]
    return ",".join(dict.fromkeys(found))


def extract_skills(text: str) -> str:
    if not text:
        return ""
    lower = text.lower()
    found = []
    for sk in SKILL_KEYWORDS:
        if sk == "Go":
            if re.search(r"\bgo\b", lower) or "golang" in lower:
                found.append("Go")
        elif sk.lower() in lower:
            found.append(sk)
    return ",".join(dict.fromkeys(found))


def infer_recruit_type(batch: str, title: str, text: str) -> str:
    combined = f"{batch} {title} {text}"
    if "实习" in combined:
        return "实习"
    if "事业编" in combined or "事业单位" in combined or "编制" in combined:
        return "事业单位编制"
    if "管培" in combined:
        return "管培生"
    return "校招全职"


def infer_grad_years(batch: str, text: str) -> str:
    combined = f"{batch} {text}"
    matches = re.findall(r"(?:20)?(2[5-9])\s*届", combined)
    if matches:
        uniq = sorted(set(f"20{y}届" for y in matches))
        return "/".join(uniq)
    m2 = re.search(r"(2[5-9](?:/2[5-9])+)\s*届", combined)
    if m2:
        return m2.group(0)
    if "27" in batch:
        return "2027届"
    if "26" in batch:
        return "2026届"
    return "2027届"


def extract_url_from_text(text: str) -> str:
    if not text:
        return ""
    m = re.search(r"https?://[^\s<>\"'，。；！？）】]+", text)
    return m.group(0).rstrip(".,;)") if m else ""


def extract_structured_from_text(raw_text: str, url: str = "", page_title: str = "") -> Dict[str, str]:
    """从招聘推文或网页正文中基于规则抽取结构化岗位字段"""
    text = clean_text(raw_text)
    title_clean = clean_text(page_title)
    combined = f"{title_clean}\n{text}"

    res: Dict[str, str] = {
        "companyName": "",
        "title": "",
        "category": "",
        "recruitType": infer_recruit_type("", title_clean, text),
        "recruitBatch": "",
        "targetGradYears": infer_grad_years(title_clean, text),
        "location": "",
        "salaryRaw": "",
        "educationReq": "",
        "majorReq": "",
        "headcount": "",
        "publishDate": "",
        "deadlineRaw": "",
        "referralCode": "",
        "applyMethod": "",
        "highlights": extract_highlights(combined),
        "skills": extract_skills(combined),
        "applyUrl": "",
        "announcementUrl": url,
        "jdClean": text[:6000],
    }

    # 企业名线索
    m_comp = re.search(r"(?:招聘单位|企业名称|公司名称|用人单位)[：:]\s*([^\n，。；]{2,40})", combined)
    if m_comp:
        res["companyName"] = m_comp.group(1).strip()
    elif title_clean:
        # 从标题如「XX公司2027届秋季校园招聘」提取前半段
        m_t = re.match(r"^([^20\d【】|\-—·\s]{2,26}?)(?:202[5-8]|2[5-8]届|校招|秋招|春招|实习|招聘|诚聘)", title_clean)
        if m_t:
            res["companyName"] = m_t.group(1).strip()

    # 岗位名线索
    m_job = re.search(r"(?:招聘岗位|岗位名称|热招岗位|职位名称|招募岗位)[：:]\s*([^\n]{2,80})", combined)
    if m_job:
        res["title"] = m_job.group(1).strip()
    elif title_clean:
        res["title"] = title_clean[:100]

    # 批次
    for pat, label in [
        (r"2027届?秋招|27届?秋招", "27届秋招"),
        (r"2027届?春招|27届?春招", "27届春招"),
        (r"2026届?秋招|26届?秋招", "26届秋招"),
        (r"2026届?春招|26届?春招", "26届春招"),
        (r"暑期实习", "暑期实习"),
        (r"实习", "实习"),
        (r"提前批", "提前批"),
        (r"秋招", "秋招"),
        (r"春招", "春招"),
    ]:
        if re.search(pat, combined):
            res["recruitBatch"] = label
            break

    # 工作地点
    m_loc = re.search(r"(?:工作地点|工作城市|招聘地点|地点|Base|base)[：:]\s*([^\n；。]{2,60})", combined)
    if m_loc:
        res["location"] = m_loc.group(1).strip()

    # 薪资
    m_sal = re.search(
        r"(?:薪资待遇|薪酬福利|薪资|参考薪资|月薪|年薪)[：:]\s*([^\n；。]{2,35})"
        r"|(\d+(?:\.\d+)?\s*[-~至]\s*\d+(?:\.\d+)?\s*[kKwW万千](?:\s*[·*×x]\s*\d+薪)?)"
        r"|(\d{2,3}\s*[-~至]\s*\d{2,3}\s*元/天)",
        combined
    )
    if m_sal:
        res["salaryRaw"] = (m_sal.group(1) or m_sal.group(2) or m_sal.group(3) or "").strip()

    # 学历
    for edu in ["博士", "硕士", "本科", "大专", "不限"]:
        if re.search(rf"(?:学历要求|学历)[^\n]{{0,12}}{edu}", combined):
            res["educationReq"] = edu
            break
    if not res["educationReq"]:
        for edu in ["硕士及以上", "本科及以上", "本科", "硕士", "博士"]:
            if edu in combined:
                res["educationReq"] = edu.replace("及以上", "")
                break

    # 专业要求
    m_maj = re.search(r"(?:专业要求|招聘专业|需求专业|相关专业|专业方向)[：:]\s*([^\n。；]{2,120})", combined)
    if m_maj:
        res["majorReq"] = m_maj.group(1).strip()
    elif "专业不限" in combined or "不限专业" in combined:
        res["majorReq"] = "专业不限"

    # 招聘人数
    m_cnt = re.search(r"(?:招聘人数|拟招|招录|需求人数)[：:]?\s*(\d+\+?\s*人|\d+-\d+人|若干)", combined)
    if m_cnt:
        res["headcount"] = m_cnt.group(1).strip()

    # 截止时间
    m_dl = re.search(
        r"(?:截止时间|报名截止|网申截止|投递截止|截止日期)[：:]?\s*([^\n，。；]{2,32})",
        combined
    )
    if m_dl:
        res["deadlineRaw"] = m_dl.group(1).strip()

    # 内推码
    m_ref = re.search(r"(?:内推码|推荐码|邀请码)[：:\s]*([A-Za-z0-9_-]{4,24})", combined)
    if m_ref:
        res["referralCode"] = m_ref.group(1).strip()

    # 投递方式 / 邮箱 / 文内网申链接
    m_email = re.search(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}", combined)
    m_apply = re.search(r"(?:投递方式|网申入口|报名方式|投递邮箱)[：:]\s*([^\n]{3,140})", combined)
    if m_apply:
        res["applyMethod"] = m_apply.group(1).strip()
    elif m_email:
        res["applyMethod"] = f"邮箱投递：{m_email.group(0)}"

    # 如果原文是公众号推文，尝试从正文中提取企业真正网申链接
    if "mp.weixin.qq.com" in url:
        for candidate in re.findall(r"https?://[^\s<>\"'，。；！？）】]+", text):
            if "mp.weixin.qq.com" not in candidate and "res.wx.qq.com" not in candidate:
                res["applyUrl"] = candidate.rstrip(".,;)")
                break
    if not res["applyUrl"]:
        res["applyUrl"] = url

    return res


def fetch_url_content_http(url: str, timeout: int = 8) -> Tuple[str, str, Optional[str], str]:
    """
    轻量 HTTP + BeautifulSoup 抓取招聘链接正文。
    返回: (status, page_title, publish_date_str, clean_body_text)
    """
    if not url or not url.startswith(("http://", "https://")):
        return ("NONE", "", None, "")
    host = (urlparse(url).hostname or "").lower()
    # 小红书等强反爬/登录墙站点快速跳过正文抓取，避免拖慢批量同步
    if any(blocked in host for blocked in ("xiaohongshu.com", "xhslink.com")):
        return ("PARTIAL", "", None, "")
    try:
        resp = requests.get(url, headers=HTTP_HEADERS, timeout=timeout, allow_redirects=True)
        if resp.status_code >= 400:
            return ("FAILED", "", None, "")
        resp.encoding = resp.apparent_encoding or "utf-8"
        html = resp.text
        soup = BeautifulSoup(html, "html.parser")

        pub_date_str: Optional[str] = None
        if "mp.weixin.qq.com" in host:
            title_el = soup.select_one("#activity-name")
            author_el = soup.select_one("#js_name")
            content_el = soup.select_one("#js_content")
            title = clean_text(title_el.get_text(" ", strip=True)) if title_el else ""
            author = clean_text(author_el.get_text(" ", strip=True)) if author_el else ""
            if author and title and author not in title:
                title = f"{author} | {title}"
            m_ct = re.search(r"var\s+ct\s*=\s*['\"]?(\d{10})['\"]?", html)
            if m_ct:
                d = parse_flexible_date(int(m_ct.group(1)))
                if d:
                    pub_date_str = d.isoformat()
            if content_el:
                body = clean_text(content_el.get_text("\n", strip=True))
                if len(body) >= 40:
                    return ("SUCCESS", title, pub_date_str, body)
            return ("PARTIAL", title, pub_date_str, "")

        # 通用网页
        title = ""
        og_title = soup.find("meta", property="og:title")
        if og_title and og_title.get("content"):
            title = clean_text(og_title["content"])
        elif soup.title and soup.title.string:
            title = clean_text(soup.title.string)

        for tag in soup(["script", "style", "noscript", "header", "footer", "nav"]):
            tag.decompose()

        body = ""
        for sel in ("article", "main", ".job-detail", ".position-detail", ".article-content", ".content", "#content"):
            el = soup.select_one(sel)
            if el:
                candidate = clean_text(el.get_text("\n", strip=True))
                if len(candidate) > len(body):
                    body = candidate
        if len(body) < 80 and soup.body:
            body = clean_text(soup.body.get_text("\n", strip=True))

        if len(body) >= 80:
            return ("SUCCESS", title, pub_date_str, body[:8000])
        return ("PARTIAL", title, pub_date_str, body)
    except Exception:
        return ("FAILED", "", None, "")


def launch_headless_browser(playwright_instance):
    """优先复用本机已安装的 Chrome 或 Edge，始终 headless=True 静默运行"""
    for channel in ("chrome", "msedge", None):
        try:
            kwargs: Dict[str, Any] = {
                "headless": True,
                "args": ["--disable-blink-features=AutomationControlled", "--no-sandbox"],
            }
            if channel:
                kwargs["channel"] = channel
            return playwright_instance.chromium.launch(**kwargs)
        except Exception:
            continue
    raise RuntimeError("未找到可用的 Chrome/Edge/Chromium 无头浏览器内核")


def find_local_browser_exe() -> Optional[str]:
    candidates = [
        r"C:\Program Files\Google\Chrome\Application\chrome.exe",
        r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe",
        r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
        r"C:\Program Files\Microsoft\Edge\Application\msedge.exe",
    ]
    for p in candidates:
        if os.path.exists(p):
            return p
    return None


def _pick_free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def _cdp_fetch_feishu_responses(url: str, scroll_steps: int = 24) -> Tuple[Dict[str, Dict[str, Any]], Dict[str, Dict[str, Any]], Dict[str, str]]:
    """
    免 Playwright 依赖的原生 Chrome/Edge 无头 CDP 网络拦截引擎（headless=new，零弹窗）。
    直接通过 Chrome DevTools Protocol 监听所有 Network.responseReceived 事件并提取飞书 Bitable JSON 响应体。
    """
    import websocket

    exe = find_local_browser_exe()
    if not exe:
        raise RuntimeError("未在本机找到 Chrome 或 Edge 可执行文件")

    port = _pick_free_port()
    user_dir = tempfile.mkdtemp(prefix="ji_cdp_")
    proc = subprocess.Popen(
        [
            exe,
            "--headless=new",
            "--disable-gpu",
            "--no-sandbox",
            "--disable-dev-shm-usage",
            "--window-size=1440,960",
            f"--remote-debugging-port={port}",
            f"--user-data-dir={user_dir}",
            "about:blank",
        ],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )

    field_map: Dict[str, Dict[str, Any]] = {}
    record_map: Dict[str, Dict[str, Any]] = {}
    table_names: Dict[str, str] = {}

    try:
        ws_url = None
        for _ in range(30):
            try:
                targets = requests.get(f"http://127.0.0.1:{port}/json", timeout=2).json()
                for t in targets:
                    if t.get("type") == "page" and t.get("webSocketDebuggerUrl"):
                        ws_url = t["webSocketDebuggerUrl"]
                        break
                if ws_url:
                    break
            except Exception:
                time.sleep(0.3)
        if not ws_url:
            raise RuntimeError("CDP 启动超时，无法连接到无头浏览器调试端口")

        ws = websocket.create_connection(ws_url, timeout=12)
        cmd_id = 0
        pending_req_ids: Dict[str, str] = {}
        body_calls: Dict[int, str] = {}

        def send_cmd(method: str, params: Optional[Dict[str, Any]] = None) -> int:
            nonlocal cmd_id
            cmd_id += 1
            ws.send(json.dumps({"id": cmd_id, "method": method, "params": params or {}}))
            return cmd_id

        def drain_events(duration_sec: float) -> None:
            end_t = time.time() + duration_sec
            while time.time() < end_t:
                ws.settimeout(max(0.1, min(0.5, end_t - time.time())))
                try:
                    raw_msg = ws.recv()
                except Exception:
                    continue
                try:
                    msg = json.loads(raw_msg)
                except Exception:
                    continue
                method = msg.get("method")
                if method == "Network.responseReceived":
                    params = msg.get("params", {})
                    req_id = params.get("requestId")
                    resp = params.get("response", {})
                    rurl = resp.get("url", "")
                    status = resp.get("status", 0)
                    mime = (resp.get("mimeType") or "").lower()
                    if req_id and status == 200 and any(k in rurl for k in ("bitable", "clientvars", "records", "blocks", "base")):
                        if "json" in mime or "text" in mime or "octet" in mime:
                            pending_req_ids[req_id] = rurl
                elif method == "Network.loadingFinished":
                    req_id = msg.get("params", {}).get("requestId")
                    if req_id and req_id in pending_req_ids:
                        rurl = pending_req_ids.pop(req_id)
                        cid = send_cmd("Network.getResponseBody", {"requestId": req_id})
                        body_calls[cid] = rurl
                elif "id" in msg and msg["id"] in body_calls:
                    body_calls.pop(msg["id"], None)
                    res = msg.get("result") or {}
                    body_str = res.get("body")
                    if not body_str:
                        continue
                    try:
                        if res.get("base64Encoded"):
                            raw_bytes = base64.b64decode(body_str)
                            if raw_bytes[:2] == b"\x1f\x8b":
                                raw_bytes = gzip.decompress(raw_bytes)
                            text = raw_bytes.decode("utf-8", errors="ignore").strip()
                        else:
                            text = body_str.strip()
                        if text.startswith(("{", "[")):
                            data = json.loads(text)
                            _harvest_bitable_json(data, field_map, record_map, table_names)
                    except Exception:
                        pass

        send_cmd("Network.enable", {"maxResourceBufferSize": 20 * 1024 * 1024, "maxTotalBufferSize": 100 * 1024 * 1024})
        send_cmd("Page.enable")
        send_cmd("Page.navigate", {"url": url})

        # 飞书多维表格首屏 chunked HTML + JS 初始化通常需要 15~30 秒；动态等待直至捕获首批记录或超时
        boot_deadline = time.time() + 45.0
        while time.time() < boot_deadline:
            drain_events(2.0)
            if len(record_map) > 0:
                drain_events(3.0)
                break

        # 平滑滚动多维表格容器触发虚拟列表分页请求
        prev_cnt = len(record_map)
        stagnant = 0
        for _ in range(scroll_steps):
            send_cmd("Input.dispatchMouseEvent", {
                "type": "mouseWheel", "x": 720, "y": 480, "deltaX": 0, "deltaY": 1600
            })
            drain_events(0.9)
            cur_cnt = len(record_map)
            if cur_cnt == prev_cnt:
                stagnant += 1
                if stagnant >= 5:
                    break
            else:
                prev_cnt = cur_cnt
                stagnant = 0

        ws.close()
    finally:
        try:
            proc.terminate()
            proc.wait(timeout=4)
        except Exception:
            proc.kill()
    return field_map, record_map, table_names


def fetch_url_content_playwright(url: str, timeout_ms: int = 16000) -> Tuple[str, str, Optional[str], str]:
    """SPA 动态页面（北森/Moka/飞书招聘等）无头渲染正文抓取（优先 Playwright，自动回退原生 Chrome CDP）"""
    try:
        from playwright.sync_api import sync_playwright
        with sync_playwright() as p:
            browser = launch_headless_browser(p)
            context = browser.new_context(
                user_agent=HTTP_HEADERS["User-Agent"],
                locale="zh-CN",
                viewport={"width": 1366, "height": 900},
            )
            page = context.new_page()
            page.goto(url, wait_until="domcontentloaded", timeout=timeout_ms)
            try:
                page.wait_for_load_state("networkidle", timeout=6000)
            except Exception:
                pass
            time.sleep(1.5)
            title = clean_text(page.title())
            body = clean_text(page.evaluate("() => document.body ? document.body.innerText : ''"))
            browser.close()
            if len(body) >= 60:
                return ("SUCCESS", title, None, body[:8000])
            return ("PARTIAL", title, None, body)
    except Exception:
        pass

    # 回退到本机 Chrome/Edge CDP 无头抓取
    try:
        import websocket
        exe = find_local_browser_exe()
        if not exe:
            return ("FAILED", "", None, "")
        port = _pick_free_port()
        user_dir = tempfile.mkdtemp(prefix="ji_url_")
        proc = subprocess.Popen(
            [exe, "--headless=new", "--disable-gpu", "--no-sandbox", f"--remote-debugging-port={port}", f"--user-data-dir={user_dir}", "about:blank"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
        )
        try:
            ws_url = None
            for _ in range(25):
                try:
                    targets = requests.get(f"http://127.0.0.1:{port}/json", timeout=2).json()
                    ws_url = next((t["webSocketDebuggerUrl"] for t in targets if t.get("type") == "page" and t.get("webSocketDebuggerUrl")), None)
                    if ws_url:
                        break
                except Exception:
                    time.sleep(0.25)
            if not ws_url:
                return ("FAILED", "", None, "")
            ws = websocket.create_connection(ws_url, timeout=10)
            ws.send(json.dumps({"id": 1, "method": "Page.navigate", "params": {"url": url}}))
            time.sleep(5.0)
            ws.send(json.dumps({"id": 2, "method": "Runtime.evaluate", "params": {"expression": "JSON.stringify({title: document.title, body: document.body ? document.body.innerText : ''})", "returnByValue": True}}))
            title, body = "", ""
            end_t = time.time() + 4.0
            while time.time() < end_t:
                msg = json.loads(ws.recv())
                if msg.get("id") == 2:
                    val = msg.get("result", {}).get("result", {}).get("value", "")
                    if val:
                        parsed = json.loads(val)
                        title = clean_text(parsed.get("title", ""))
                        body = clean_text(parsed.get("body", ""))
                    break
            ws.close()
            if len(body) >= 60:
                return ("SUCCESS", title, None, body[:8000])
            return ("PARTIAL", title, None, body)
        finally:
            proc.terminate()
    except Exception:
        return ("FAILED", "", None, "")


# ==================== 飞书 Bitable 深度 JSON 解析器 ====================

def _extract_feishu_cell_value(raw_val: Any, field_meta: Dict[str, Any]) -> Tuple[str, str]:
    """
    将飞书 Bitable 单元格原始值解码为 (display_text, extracted_url)。
    兼容：纯文本、富文本段列表、超链接对象、单选/多选选项ID、时间戳、数字/布尔。
    """
    if raw_val is None:
        return ("", "")

    field_type = field_meta.get("type")
    options_map: Dict[str, str] = field_meta.get("options", {})

    # 单选/多选映射（Feishu Bitable type 3=SingleSelect, 4=MultiSelect）
    if isinstance(raw_val, str):
        if raw_val in options_map:
            return (options_map[raw_val], "")
        return (raw_val.strip(), extract_url_from_text(raw_val))

    if isinstance(raw_val, (int, float)):
        # 日期字段（Feishu Bitable type 5=DateTime, 1001=CreatedTime, 1002=ModifiedTime）
        if field_type in (5, 1001, 1002) or raw_val > 1e11:
            d = parse_flexible_date(raw_val)
            if d:
                return (d.isoformat(), "")
        return (str(raw_val), "")

    if isinstance(raw_val, dict):
        # 超链接对象: {"link": "...", "text": "..."} 或 {"url": "...", "text": "..."}
        link = raw_val.get("link") or raw_val.get("url") or ""
        text = raw_val.get("text") or raw_val.get("name") or raw_val.get("value") or ""
        if isinstance(text, list):
            t2, u2 = _extract_feishu_cell_value(text, field_meta)
            return (t2 or link, link or u2)
        if not text and "value" in raw_val:
            return _extract_feishu_cell_value(raw_val["value"], field_meta)
        return (str(text).strip() if text else str(link).strip(), str(link).strip())

    if isinstance(raw_val, list):
        texts: List[str] = []
        urls: List[str] = []
        for item in raw_val:
            t, u = _extract_feishu_cell_value(item, field_meta)
            if t:
                texts.append(t)
            if u:
                urls.append(u)
        joiner = "" if all(isinstance(x, dict) and "text" in x for x in raw_val) else "、"
        return (joiner.join(texts).strip(), urls[0] if urls else "")

    return (str(raw_val).strip(), "")


def _harvest_bitable_json(payload: Any, field_map: Dict[str, Dict[str, Any]],
                          record_map: Dict[str, Dict[str, Any]],
                          table_names: Dict[str, str]) -> None:
    """
    递归扫描飞书 Bitable 任意 API JSON 响应，自动提取：
    - fieldMap / fields（字段 ID -> 字段名称、类型、选项枚举字典）
    - recordMap / records（记录 ID -> 字段值映射及创建/更新时间）
    """
    if isinstance(payload, list):
        for item in payload:
            _harvest_bitable_json(item, field_map, record_map, table_names)
        return
    if not isinstance(payload, dict):
        return

    # 1. 提取表名
    if "tableId" in payload and "name" in payload and isinstance(payload["name"], str):
        table_names[str(payload["tableId"])] = payload["name"]

    # 2. 提取 fieldMap（Feishu Bitable 客户端经典结构: {"fldXXXX": {"id": "fldXXXX", "name": "...", "type": ..., "property": {"options": [...]}}}）
    fm = payload.get("fieldMap")
    if isinstance(fm, dict):
        for fid, fobj in fm.items():
            if isinstance(fobj, dict) and isinstance(fobj.get("name"), str):
                opts: Dict[str, str] = {}
                prop = fobj.get("property") or {}
                if isinstance(prop, dict):
                    for opt in prop.get("options") or []:
                        if isinstance(opt, dict) and opt.get("id") and opt.get("name"):
                            opts[str(opt["id"])] = str(opt["name"])
                field_map[str(fid)] = {
                    "id": str(fid),
                    "name": fobj["name"].strip(),
                    "type": fobj.get("type"),
                    "options": opts,
                }

    # 也兼容 fields 为数组的形式
    flist = payload.get("fields")
    if isinstance(flist, list):
        for fobj in flist:
            if isinstance(fobj, dict) and fobj.get("id") and fobj.get("name"):
                opts = {}
                prop = fobj.get("property") or {}
                if isinstance(prop, dict):
                    for opt in prop.get("options") or []:
                        if isinstance(opt, dict) and opt.get("id") and opt.get("name"):
                            opts[str(opt["id"])] = str(opt["name"])
                field_map[str(fobj["id"])] = {
                    "id": str(fobj["id"]),
                    "name": str(fobj["name"]).strip(),
                    "type": fobj.get("type"),
                    "options": opts,
                }

    # 3. 提取 recordMap（Feishu Bitable 客户端经典结构: {"recXXXX": {"id": "recXXXX", "fields": {"fldXXXX": ...}, "createdTime": ...}}）
    rm = payload.get("recordMap")
    if isinstance(rm, dict):
        for rid, robj in rm.items():
            if isinstance(robj, dict) and isinstance(robj.get("fields"), dict):
                record_map[str(rid)] = robj

    # 也兼容 records 为字典或列表的形式
    recs = payload.get("records")
    if isinstance(recs, dict):
        for rid, robj in recs.items():
            if isinstance(robj, dict) and isinstance(robj.get("fields"), dict):
                record_map[str(rid)] = robj
    elif isinstance(recs, list):
        for robj in recs:
            if isinstance(robj, dict) and isinstance(robj.get("fields"), dict):
                rid = str(robj.get("record_id") or robj.get("id") or hashlib.md5(json.dumps(robj, sort_keys=True, ensure_ascii=False).encode()).hexdigest()[:12])
                record_map[rid] = robj

    # 递归向下搜索（避免陷入 recordMap 内部浪费时间）
    for k, v in payload.items():
        if k in ("recordMap", "fieldMap"):
            continue
        if isinstance(v, (dict, list)):
            _harvest_bitable_json(v, field_map, record_map, table_names)


def _match_column(col_values: Dict[str, Tuple[str, str]], *keywords: str) -> Tuple[str, str]:
    """按列名关键词优先级模糊匹配单元格的 (text, url)"""
    for kw in keywords:
        for col_name, val in col_values.items():
            if col_name == kw and (val[0] or val[1]):
                return val
    for kw in keywords:
        for col_name, val in col_values.items():
            if kw in col_name and (val[0] or val[1]):
                return val
    return ("", "")


def _decode_gz_json(val: Any) -> Any:
    if isinstance(val, str) and val.startswith("H4sI"):
        return json.loads(gzip.decompress(base64.b64decode(val)).decode("utf-8"))
    return val


def _parse_feishu_url(url: str) -> Tuple[str, str]:
    parsed = urlparse(url)
    host = f"{parsed.scheme}://{parsed.netloc}"
    m = re.search(r"/(?:base|bitable|wiki)/([A-Za-z0-9]+)", parsed.path)
    if not m:
        raise ValueError(f"无法从链接解析飞书多维表格 token: {url}")
    return host, m.group(1)


def map_feishu_record_to_row(
    rec_id: str,
    rec_obj: Dict[str, Any],
    field_map: Dict[str, Dict[str, Any]],
    source_url: str,
    table_tag: str,
) -> Optional[Dict[str, str]]:
    if isinstance(rec_obj.get("fields"), dict):
        fields = rec_obj["fields"]
    else:
        fields = {k: v for k, v in rec_obj.items() if k.startswith("fld")}

    col_values: Dict[str, Tuple[str, str]] = {}
    all_urls: List[str] = []
    extra_notes: List[str] = []
    no_written_exam = False
    fallback_mod_ts: Optional[int] = None

    for fid, raw_cell in fields.items():
        fmeta = field_map.get(fid, {"name": fid, "type": None, "options": {}})
        col_name = fmeta["name"]
        if isinstance(raw_cell, dict):
            mt = raw_cell.get("modifiedTime")
            if isinstance(mt, (int, float)) and (fallback_mod_ts is None or mt > fallback_mod_ts):
                fallback_mod_ts = int(mt)
            val_inner = raw_cell["value"] if ("value" in raw_cell and "link" not in raw_cell) else raw_cell
        else:
            val_inner = raw_cell

        # 特殊处理布尔勾选列（例如表一「免笔试」type=7）
        if isinstance(val_inner, bool):
            if val_inner and "免笔试" in col_name:
                no_written_exam = True
            continue

        text, link = _extract_feishu_cell_value(val_inner, fmeta)
        if text or link:
            col_values[col_name] = (text, link)
            if link:
                all_urls.append(link)

    company, _ = _match_column(col_values, "公司名称", "企业名称", "招聘单位", "公司", "企业", "单位名称", "单位")
    title, _ = _match_column(col_values, "可投岗位", "招聘岗位", "岗位名称", "职位名称", "岗位", "职位", "招聘职位", "热招岗位")
    if not company:
        return None
    if not title:
        title = f"{company} 校招综合岗"

    category, _ = _match_column(col_values, "岗位类别", "职位类别", "岗位方向", "分类")
    batch, _ = _match_column(col_values, "批次", "校招批次", "招聘批次", "招聘类型", "招聘项目")
    grad_years, _ = _match_column(col_values, "届次", "招聘对象", "面向届别", "届别", "毕业年份", "面向人群", "对象")
    location, _ = _match_column(col_values, "工作地", "工作地点（筛选不要选这列）", "工作城市", "工作地点", "地点②-筛地点选这里！！！！！！", "城市", "地点", "base", "Base", "地区")
    salary, _ = _match_column(col_values, "薪资待遇", "参考薪资", "薪资", "待遇", "薪酬")
    education, _ = _match_column(col_values, "学历要求", "学历")
    major, _ = _match_column(col_values, "专业要求", "专业", "需求专业", "招聘专业")
    headcount, _ = _match_column(col_values, "招聘人数", "人数")
    industry, _ = _match_column(col_values, "所属行业", "行业大类", "行业", "行业分类", "领域")
    company_type, _ = _match_column(col_values, "企业性质", "单位性质", "公司性质", "性质")
    pub_raw, _ = _match_column(col_values, "更新日期", "更新时间", "发布日期", "发布时间", "录入日期", "日期", "收录时间", "具体筛选时间")
    deadline_raw, _ = _match_column(col_values, "截止时间", "截止日期", "网申截止", "投递截止", "截止")
    referral, _ = _match_column(col_values, "内推码", "推荐码", "暗号")
    note, _ = _match_column(col_values, "备注", "备注/提示", "岗位JD", "岗位描述", "说明", "详情", "招聘说明", "公司评价")
    extra_tag_col, _ = _match_column(col_values, "文本 7")

    # 投递链接 & 官方公告链接
    apply_text, apply_link = _match_column(col_values, "投递渠道", "投递链接", "网申链接", "投递方式", "投递入口", "报名链接", "官网链接")
    ann_text, ann_link = _match_column(col_values, "企业招聘公告", "官方公告", "公告链接", "原文链接")

    apply_url = apply_link or extract_url_from_text(apply_text) or ann_link or extract_url_from_text(ann_text) or (all_urls[0] if all_urls else "")
    announcement_url = ann_link or extract_url_from_text(ann_text) or (apply_url if "mp.weixin.qq.com" in apply_url else "")
    apply_method_val = ""
    if apply_text and not apply_text.startswith(("http://", "https://", "➡️")):
        apply_method_val = apply_text[:240]

    # 解析发布日期（优先字段列，次选 modifiedTime）
    pub_date = parse_flexible_date(pub_raw)
    if not pub_date and fallback_mod_ts:
        pub_date = parse_flexible_date(fallback_mod_ts)

    # 拼装丰富 JD 摘要
    if location:
        extra_notes.append(f"工作地点：{location}")
    if grad_years:
        extra_notes.append(f"面向届别：{grad_years}")
    if major:
        extra_notes.append(f"专业要求：{major}")
    if deadline_raw:
        extra_notes.append(f"截止时间：{deadline_raw}")
    if referral:
        extra_notes.append(f"内推码：{referral}")
    if extra_tag_col:
        extra_notes.append(f"标签：{extra_tag_col}")
    if note:
        extra_notes.append(f"说明：{note}")
    jd_base = "；".join(extra_notes)

    combined_for_tags = f"{batch} {title} {note} {company_type} {grad_years} {extra_tag_col}"
    hl_list = [h for h in extract_highlights(combined_for_tags).split(",") if h]
    if no_written_exam and "免笔试" not in hl_list:
        hl_list.insert(0, "免笔试")
    highlights = ",".join(hl_list)
    skills = extract_skills(f"{title} {major} {note}")
    recruit_type = infer_recruit_type(batch, title, combined_for_tags)
    target_grad = grad_years or infer_grad_years(batch, combined_for_tags)

    return {
        "企业名称": clean_text(company)[:120],
        "岗位名称": clean_text(title)[:120],
        "岗位类别": clean_text(category),
        "招聘类型": recruit_type,
        "校招批次": clean_text(batch) or ("实习" if recruit_type == "实习" else "27届秋招"),
        "面向届别": clean_text(target_grad)[:60],
        "工作城市": clean_text(location) or "全国",
        "薪资待遇": clean_text(salary) or "薪资面议",
        "学历要求": clean_text(education) or "本科",
        "专业要求": clean_text(major)[:240],
        "招聘人数": clean_text(headcount)[:30],
        "所属行业": clean_text(industry),
        "企业性质": clean_text(company_type),
        "发布日期": pub_date.isoformat() if pub_date else "",
        "截止时间": clean_text(deadline_raw)[:60],
        "内推码": clean_text(referral)[:60],
        "投递方式": clean_text(apply_method_val)[:240],
        "亮点标签": highlights,
        "技能标签": skills,
        "岗位JD": jd_base,
        "投递链接": apply_url,
        "公告原文链接": announcement_url,
        "链接抓取状态": "NONE",
        "来源ID": f"FEISHU-{table_tag}-{rec_id}",
        "来源链接": source_url,
    }


def _http_get_with_retry(
    session: requests.Session,
    url: str,
    timeout: int = 20,
    retries: int = 3,
    headers: Optional[Dict[str, str]] = None,
) -> requests.Response:
    """带指数退避与 429 Retry-After 处理的稳定 GET 请求"""
    last_err: Optional[Exception] = None
    for attempt in range(retries):
        try:
            r = session.get(url, timeout=timeout, headers=headers)
            if r.status_code == 200:
                return r
            if r.status_code in (429, 500, 502, 503, 504):
                retry_after_raw = r.headers.get("Retry-After", "").strip()
                wait_sec = 0.0
                if retry_after_raw.isdigit():
                    wait_sec = min(float(retry_after_raw), 10.0)
                else:
                    wait_sec = min(0.8 * (2 ** attempt), 6.0)
                last_err = RuntimeError(f"HTTP {r.status_code}")
                if attempt < retries - 1:
                    time.sleep(wait_sec)
                    continue
                return r
            return r
        except Exception as ex:
            last_err = ex
            if attempt < retries - 1:
                time.sleep(min(0.8 * (2 ** attempt), 6.0))
    if last_err is not None:
        raise last_err
    raise RuntimeError(f"请求失败: {url}")


def collect_feishu_base(url: str, table_tag: str, since_date: Optional[date], max_rows: int = 30000) -> Tuple[List[Dict[str, str]], List[str]]:
    """直接调用飞书多维表格原生 /clientvars 与 /records 分页 Gzip 接口，高速无损拉取全量记录"""
    host, token = _parse_feishu_url(url)
    warnings: List[str] = []
    session = requests.Session()
    session.headers.update({
        "User-Agent": HTTP_HEADERS["User-Agent"],
        "Referer": f"{host}/base/{token}",
        "Accept": "application/json, text/plain, */*",
    })

    print(f"[Feishu] {table_tag} 正在建立匿名会话并获取表格元数据: {url}", file=sys.stderr)
    init_resp = _http_get_with_retry(session, url, timeout=25, retries=3)
    if init_resp.status_code >= 400:
        raise RuntimeError(f"{table_tag} 访问飞书页面失败: HTTP {init_resp.status_code}")
    csrf = session.cookies.get("swp_csrf_token", "")
    if csrf:
        session.headers["x-csrftoken"] = csrf

    cv_http = _http_get_with_retry(session, f"{host}/space/api/v1/bitable/{token}/clientvars", timeout=25, retries=3)
    if cv_http.status_code != 200:
        raise RuntimeError(f"{table_tag} clientvars 接口异常: HTTP {cv_http.status_code}")
    cv_resp = cv_http.json()
    tbl = _decode_gz_json((cv_resp.get("data") or {}).get("table"))
    if not isinstance(tbl, dict):
        msg = cv_resp.get("msg") or f"code={cv_resp.get('code')}"
        raise RuntimeError(f"{table_tag} 未能解压表格元数据: {msg}")

    table_id = (tbl.get("meta") or {}).get("id")
    view_id = tbl.get("currentView")
    total_records = int(tbl.get("recordCount") or (tbl.get("meta") or {}).get("recordsNum") or 0)

    # 构建字段元数据字典（含单选/多选枚举映射）
    field_map: Dict[str, Dict[str, Any]] = {}
    for fid, fobj in (tbl.get("fieldMap") or {}).items():
        if isinstance(fobj, dict) and isinstance(fobj.get("name"), str):
            opts: Dict[str, str] = {}
            prop = fobj.get("property") or {}
            if isinstance(prop, dict):
                for opt in prop.get("options") or []:
                    if isinstance(opt, dict) and opt.get("id") and opt.get("name"):
                        opts[str(opt["id"])] = str(opt["name"])
            field_map[str(fid)] = {
                "id": str(fid),
                "name": fobj["name"].strip(),
                "type": fobj.get("type"),
                "options": opts,
            }

    record_map: Dict[str, Dict[str, Any]] = {}
    first_rm = tbl.get("recordMap") or {}
    if isinstance(first_rm, dict):
        record_map.update(first_rm)

    # 并发分页拉取全部剩余记录（每页 200 条，并发降至 4 避免触发飞书限流）
    offsets = list(range(200, total_records, 200))
    print(
        f"[Feishu] {table_tag} 元数据就绪：table={table_id}, 字段={len(field_map)}, 总记录={total_records}, 需拉取分页={len(offsets)}",
        file=sys.stderr,
    )

    def fetch_page(off: int) -> Tuple[int, Dict[str, Dict[str, Any]], bool]:
        ep = f"{host}/space/api/v1/bitable/{token}/records?table_id={table_id}&view_id={view_id}&offset={off}&limit=200"
        try:
            r = _http_get_with_retry(session, ep, timeout=20, retries=3)
            if r.status_code == 200:
                rj = r.json()
                recs = _decode_gz_json((rj.get("data") or {}).get("records"))
                if isinstance(recs, dict) and isinstance(recs.get("recordMap"), dict):
                    return (off, recs["recordMap"], True)
        except Exception:
            pass
        return (off, {}, False)

    failed_offsets: List[int] = []
    if offsets and table_id and view_id:
        with ThreadPoolExecutor(max_workers=4) as pool:
            futs = [pool.submit(fetch_page, off) for off in offsets]
            for fut in as_completed(futs):
                try:
                    off, page_rm, ok = fut.result()
                    if ok:
                        record_map.update(page_rm)
                    else:
                        failed_offsets.append(off)
                except Exception:
                    pass

        # 对失败分页做一轮串行补拉，降低瞬时抖动导致的数据缺失
        if failed_offsets:
            still_failed: List[int] = []
            print(f"[Feishu] {table_tag} 补拉失败分页 {len(failed_offsets)} 页...", file=sys.stderr)
            for off in sorted(failed_offsets):
                time.sleep(0.6)
                _, page_rm, ok = fetch_page(off)
                if ok:
                    record_map.update(page_rm)
                else:
                    still_failed.append(off)
            if still_failed:
                w = f"{table_tag} 有 {len(still_failed)}/{len(offsets)} 个分页拉取失败"
                warnings.append(w)
                print(f"[Feishu] 警告: {w}", file=sys.stderr)

    print(f"[Feishu] {table_tag} 全量拉取完成：合并原始记录 {len(record_map)} 条", file=sys.stderr)

    rows: List[Dict[str, str]] = []
    seen_keys = set()
    for rec_id, rec_obj in record_map.items():
        if not isinstance(rec_obj, dict):
            continue
        mapped = map_feishu_record_to_row(rec_id, rec_obj, field_map, url, table_tag)
        if not mapped:
            continue

        # 按起始日期精准筛选（例如 2026-10-01 至今）
        if since_date is not None:
            pub_d = parse_flexible_date(mapped["发布日期"])
            if pub_d is None or pub_d < since_date:
                continue

        dedup_sig = f"{mapped['企业名称']}|{mapped['岗位名称']}|{mapped['工作城市']}|{mapped['校招批次']}"
        if dedup_sig in seen_keys:
            continue
        seen_keys.add(dedup_sig)
        rows.append(mapped)
        if len(rows) >= max_rows:
            break

    # 按发布日期降序排序（最新的排前面）
    rows.sort(key=lambda r: r.get("发布日期") or "", reverse=True)
    print(
        f"[Feishu] {table_tag} 日期筛选(>={since_date})与去重后保留 {len(rows)} 条有效招聘记录",
        file=sys.stderr,
    )
    return rows, warnings


def enrich_rows_from_links(
    rows: List[Dict[str, str]],
    max_workers: int = 6,
    max_enrich: int = 120,
    time_budget_sec: int = 90,
) -> Tuple[int, int]:
    """并发抓取招聘链接（公众号/公告/直连官网）正文，带总耗时预算防止外链拖垮整次同步"""
    targets = [r for r in rows if r.get("投递链接") and r["投递链接"].startswith(("http://", "https://"))][:max_enrich]
    if not targets:
        return (0, 0)
    print(f"[Enrich] 开始并发抓取 {len(targets)} 条招聘链接正文（时间预算 {time_budget_sec}s）...", file=sys.stderr)
    deadline = time.monotonic() + max(10, time_budget_sec)

    def _enrich_one(row: Dict[str, str]) -> str:
        if time.monotonic() >= deadline:
            return "SKIPPED_BUDGET"
        url = row["投递链接"]
        status, page_title, pub_date_str, body = fetch_url_content_http(url, timeout=8)
        row["链接抓取状态"] = status
        if status == "SUCCESS" and body:
            parsed = extract_structured_from_text(body, url, page_title)
            if pub_date_str and not row.get("发布日期"):
                row["发布日期"] = pub_date_str
            if parsed["majorReq"] and not row.get("专业要求"):
                row["专业要求"] = parsed["majorReq"]
            if parsed["deadlineRaw"] and not row.get("截止时间"):
                row["截止时间"] = parsed["deadlineRaw"]
            if parsed["referralCode"] and not row.get("内推码"):
                row["内推码"] = parsed["referralCode"]
            if parsed["applyMethod"] and not row.get("投递方式"):
                row["投递方式"] = parsed["applyMethod"]
            if parsed["headcount"] and not row.get("招聘人数"):
                row["招聘人数"] = parsed["headcount"]
            if parsed["highlights"]:
                merged_hl = ",".join(dict.fromkeys(
                    [x for x in (row.get("亮点标签", "").split(",") + parsed["highlights"].split(",")) if x]
                ))
                row["亮点标签"] = merged_hl
            if parsed["skills"]:
                merged_sk = ",".join(dict.fromkeys(
                    [x for x in (row.get("技能标签", "").split(",") + parsed["skills"].split(",")) if x]
                ))
                row["技能标签"] = merged_sk
            if "mp.weixin.qq.com" in url:
                row["公告原文链接"] = url
                if parsed["applyUrl"] and parsed["applyUrl"] != url:
                    row["投递链接"] = parsed["applyUrl"]
            # 合并原表摘要与抓取正文
            base_jd = row.get("岗位JD") or ""
            snippet = body[:3500]
            row["岗位JD"] = f"{base_jd}\n\n【原文链接抓取详情】\n{snippet}".strip() if base_jd else snippet
        return status

    ok_cnt = 0
    with ThreadPoolExecutor(max_workers=max_workers) as pool:
        futures = [pool.submit(_enrich_one, r) for r in targets]
        for fut in as_completed(futures):
            try:
                if fut.result() == "SUCCESS":
                    ok_cnt += 1
            except Exception:
                pass
    print(f"[Enrich] 链接正文抓取完成：成功补充 {ok_cnt}/{len(targets)} 条", file=sys.stderr)
    return (len(targets), ok_cnt)


def export_csv(rows: List[Dict[str, str]], output_path: Path) -> None:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = output_path.with_suffix(output_path.suffix + ".tmp")
    with tmp_path.open("w", newline="", encoding="utf-8-sig") as f:
        writer = csv.DictWriter(f, fieldnames=CSV_HEADERS, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)
    os.replace(tmp_path, output_path)


def export_json(rows: List[Dict[str, str]], output_path: Path) -> None:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = output_path.with_suffix(output_path.suffix + ".tmp")
    with tmp_path.open("w", encoding="utf-8") as f:
        json.dump(rows, f, ensure_ascii=False, indent=2)
    os.replace(tmp_path, output_path)


def run_single_url_extract(url: str) -> None:
    status, title, pub_date_str, body = fetch_url_content_http(url, timeout=10)
    if status != "SUCCESS" or len(body) < 80:
        pw_status, pw_title, pw_pub, pw_body = fetch_url_content_playwright(url, timeout_ms=16000)
        if len(pw_body) > len(body):
            status, title, pub_date_str, body = pw_status, (pw_title or title), (pw_pub or pub_date_str), pw_body
    draft = extract_structured_from_text(body, url, title)
    if pub_date_str and not draft.get("publishDate"):
        draft["publishDate"] = pub_date_str
    draft["linkParseStatus"] = status
    draft["pageTitle"] = title
    print(json.dumps(draft, ensure_ascii=False))


def main() -> None:
    parser = argparse.ArgumentParser(description="JobInsight 飞书校招多维表格深度采集与外链解析器")
    parser.add_argument("--url", action="append", help="飞书多维表格 URL（可传多次；不传时采集内置双飞书表）")
    parser.add_argument("--out", default="collector/output/feishu_jobs.csv", help="输出 CSV 路径")
    parser.add_argument("--json-out", default="collector/output/feishu_oct_2026_jobs.json", help="输出 JSON 路径")
    parser.add_argument("--since", default="2026-10-01", help="仅保留该发布/有效日期及之后的记录 (YYYY-MM-DD)")
    parser.add_argument("--max-rows", type=int, default=30000, help="单表最大采集行数")
    parser.add_argument("--enrich-links", action="store_true", help="是否并发抓取投递/公众号链接正文补全 JD")
    parser.add_argument("--max-enrich", type=int, default=120, help="单次最多抓取补全的外链数量")
    parser.add_argument("--extract-url", help="单链接解析模式：抓取单个招聘链接并输出结构化 JSON 到 stdout")
    args = parser.parse_args()

    if args.extract_url:
        run_single_url_extract(args.extract_url)
        return

    since_date = parse_flexible_date(args.since) if args.since else None
    target_urls = args.url if args.url else DEFAULT_FEISHU_URLS

    all_rows: List[Dict[str, str]] = []
    cross_table_index: Dict[str, int] = {}
    cross_table_dups = 0
    succeeded_tables = 0
    errors: List[str] = []

    def _cross_dedup_key(r: Dict[str, str]) -> str:
        comp = re.sub(r"[\s（）()·\-_]+", "", (r.get("企业名称") or "").strip().lower())
        title = re.sub(r"\s+", " ", (r.get("岗位名称") or "").strip().lower())
        city = (r.get("工作城市") or "").strip().lower()
        batch = (r.get("校招批次") or "").strip().lower()
        return f"{comp}|{title}|{city}|{batch}"

    def _row_richness(r: Dict[str, str]) -> int:
        score = 0
        if r.get("薪资待遇") and r.get("薪资待遇") != "薪资面议":
            score += 4
        if r.get("岗位JD"):
            score += min(len(r["岗位JD"]) // 80, 5)
        for col in ("截止时间", "投递链接", "专业要求", "亮点标签", "内推码"):
            if r.get(col):
                score += 1
        return score

    for idx, url in enumerate(target_urls, start=1):
        try:
            part, warnings = collect_feishu_base(url, f"T{idx}", since_date, args.max_rows)
            for row in part:
                k = _cross_dedup_key(row)
                if k in cross_table_index:
                    cross_table_dups += 1
                    pos = cross_table_index[k]
                    prev = all_rows[pos]
                    if _row_richness(row) > _row_richness(prev):
                        # 保留字段更丰富的一条，并补充缺失字段
                        for col in CSV_HEADERS:
                            if not row.get(col) and prev.get(col):
                                row[col] = prev[col]
                        all_rows[pos] = row
                    else:
                        for col in CSV_HEADERS:
                            if not prev.get(col) and row.get(col):
                                prev[col] = row[col]
                else:
                    cross_table_index[k] = len(all_rows)
                    all_rows.append(row)
            succeeded_tables += 1
            errors.extend(warnings)
        except Exception as e:
            msg = f"T{idx} 采集异常: {e}"
            errors.append(msg)
            print(f"[Feishu] {msg}", file=sys.stderr)
    if cross_table_dups > 0:
        print(f"[Feishu] 跨表双源去重完成：合并重复岗位 {cross_table_dups} 条，保留唯一岗位 {len(all_rows)} 条", file=sys.stderr)

    enrich_attempted, enrich_ok = 0, 0
    if args.enrich_links and all_rows:
        enrich_attempted, enrich_ok = enrich_rows_from_links(
            all_rows, max_workers=6, max_enrich=args.max_enrich, time_budget_sec=90
        )

    out_csv = Path(args.out)
    # 仅在至少成功采集一张表时原子写入输出文件，防止失败覆盖已有历史数据
    if succeeded_tables > 0:
        export_csv(all_rows, out_csv)
        if args.json_out:
            export_json(all_rows, Path(args.json_out))

    summary = {
        "succeededTables": succeeded_tables,
        "totalTables": len(target_urls),
        "rowsExported": len(all_rows),
        "enrichAttempted": enrich_attempted,
        "enrichSucceeded": enrich_ok,
        "errors": errors,
    }
    print(f"[SUMMARY] {json.dumps(summary, ensure_ascii=False)}", file=sys.stderr)

    if succeeded_tables == 0:
        print("采集失败：所有飞书数据源均未能成功拉取", file=sys.stderr)
        sys.exit(1)

    print(f"采集完成：成功 {succeeded_tables}/{len(target_urls)} 表，共导出 {len(all_rows)} 条记录 -> CSV: {out_csv} | JSON: {args.json_out}")


if __name__ == "__main__":
    main()
