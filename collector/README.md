# JobInsight 数据采集辅助工具（可选）

本目录为独立运行的 Python 3.11 辅助采集脚本，**不作为主系统运行必需依赖**。

## 使用方法

```bash
pip install -r requirements.txt
playwright install chromium
python feishu_collector.py --url "https://your-public-table-url" --out output/jobs.csv
```

生成标准 CSV 后，可通过后台「数据导入与同步」页面上传入库（自动清洗与幂等去重）。
