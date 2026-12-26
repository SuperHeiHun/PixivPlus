# PixivPlus 可选漫画服务

默认使用 Android 本机日文识别。此目录是独立的 CPU 服务，供有自建环境的用户选择。它负责检测、识别和背景修复；文字翻译和最终排版由手机端负责。服务不接收 Pixiv 登录信息、作品地址或翻译服务密钥。请只处理有权上传的图片。

## 部署

1. 在独立 Python 3.11 或 3.12 环境进入本目录，运行 `python -m pip install -r requirements.txt`。建议先分配 8 GiB 可用内存并实测峰值。只启动一个 worker。不要直接向公网开放应用端口。
2. 管理员在服务器上准备可信的模型目录，设置 `MANGA_MODELS` 为其绝对路径。代码不包含权重和下载器；请核对来源、版本、许可和文件校验值。不要加载不可信的模型文件。
   - `ctd.onnx`：[Comic Text Detector](https://github.com/dmMaze/comic-text-detector) 的 `comictextdetector.pt.onnx` 兼容导出，RGB float32 `[1,3,1024,1024]`，范围 0 到 1，输出需要单通道文字概率图 `[1,1,H,W]`。
   - `manga-ocr/`：[Manga OCR Base](https://huggingface.co/kha-white/manga-ocr-base) 完整本地 Transformers 目录，包含处理器、分词器、配置及权重。仅使用本地文件。
   - `lama.pt`（可选）：[LaMa](https://github.com/advimman/lama) 兼容的 TorchScript 导出，接收 RGB `[1,3,H,W]` 和白色表示待修复区域的 `[1,1,H,W]` 两个 float32 张量，输出 RGB 张量，值域均为 0 到 1。原始训练检查点不能直接使用。没有此文件时采用 OpenCV Telea，蒙版过密时手机显示译文框。
3. 通过部署环境设置独立的长随机 ASCII 令牌 `MANGA_TOKEN`。启动 `python -m uvicorn server:app --host 127.0.0.1 --port 8080 --workers 1 --no-access-log`。在前置代理配置受手机信任的 HTTPS、请求体上限 8 MiB、限速和超时，禁用请求正文、响应和认证头日志。服务串行执行，繁忙时返回 429。首次请求会加载模型，手机读取超时为 120 秒。
4. 模块设置首页 / 图片翻译（Beta）填写 HTTPS 根地址与独立令牌，点击自建漫画识别与背景修复，核对地址后授权。更改地址会清空令牌。模型替换后请清除图片翻译缓存。点击对应的关闭按钮可撤销后续上传。
5. 视觉辅助独立可选。使用支持图片输入的 OpenAI 兼容接口，填好 HTTPS 地址、模型及密钥后单独授权。启用两项时一页可能分别发往两个地址；批量翻译和 WiFi 预译同样适用。视觉模型只能按编号翻译对白。未授权时不会自动上传，服务失败也不会改投其他图片服务。

## 接口

`POST /v1/image/translate`，`Content-Type: image/jpeg`，`Authorization: Bearer <token>`。正文为重新编码的 JPEG，长边最多 1920。返回 HTTP 200 JSON（最多 10 MiB）：

```json
{"width":800,"height":1200,"regions":[{"x":540,"y":58,"w":65,"h":220,"text":"こんにちは"}]}
```

坐标为左上角起算的整数像素。按阅读顺序最多 40 个区域，单块不超过整图 1/3。可同时附 `mask`、`patch` 两个 Base64 PNG 字符串，尺寸必须等于区域宽高。前者白色代表替换，后者是未排字的背景。缺失该对字段则保留底图并用译文框。无文字返回空数组。身份校验失败为 401，输入错误为 400/413/415，模型不可用为 503。

`python -B -m unittest -v test_server` 使用模拟检测和识别、实际 Telea 和 PNG 编解码验证协议。真实模型需要在部署环境另测，重点检查竖排、白字、网点背景、长对白、误擦及单页耗时。
