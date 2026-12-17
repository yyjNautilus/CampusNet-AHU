#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
可复用高速下载器 (Windows, 零第三方依赖)
======================================

设计目标: 后续写的其它软件也可以直接复制本文件复用。

下载策略(自动降级, 全程只用 Python 标准库):
  1. 内置多线程分段下载: 服务端支持 Range 时按 8 段并发, 各写各的文件偏移;
  2. 不支持分段时回退单连接流式下载;
  3. 直连失败按镜像列表兜底; 大小与声明不符判失败。
  4. (可选加速) 若打包目录或 PATH 里存在 aria2c.exe, 可走 aria2 多连接;
     找不到或失败都自动回退到内置引擎, 不影响主流程。

对外只暴露一个接口:
    download(url, dest, mirrors=None, progress=None, expected_size=0, timeout=15) -> str

参数:
    url            直连地址
    dest           目标本地文件路径
    mirrors        可选镜像地址列表, 直连失败时按顺序尝试
    progress       可选回调 progress(done: int, total: int)
    expected_size  可选, Release 声明的字节数; 下载完成后校验大小, 不符则判失败
    timeout        单次读写超时(秒)

返回: 目标文件路径; 任何失败都抛异常, 由调用方落日志/提示。
"""

from __future__ import annotations

import os
import shutil
import subprocess
import threading
import urllib.error
import urllib.request

SEGMENTS = 8


# ---------------------------------------------------------------------------
# aria2 可选探测(默认不依赖, 找不到就用内置引擎)
# ---------------------------------------------------------------------------

def find_aria2() -> str | None:
    """按顺序找 aria2c.exe: 打包工具目录 -> PATH。找不到返回 None。"""
    here = os.path.dirname(os.path.abspath(__file__))
    candidates = [
        os.path.join(here, "tools", "aria2", "aria2c.exe"),
        os.path.join(here, "aria2c.exe"),
    ]
    on_path = shutil.which("aria2c")
    if on_path:
        candidates.append(on_path)
    for c in candidates:
        if c and os.path.exists(c):
            return c
    return None


def _download_aria2(aria: str, url: str, dest: str, mirrors,
                    expected_size: int) -> str:
    directory = os.path.dirname(dest)
    name = os.path.basename(dest)
    cmd = [
        aria, "-x", "16", "-s", "16", "-k", "1M", "-c",
        "--file-allocation=none",
        "--console-log-level=warn",
        "--summary-interval=0",
        "-d", directory, "-o", name, url,
    ]
    for m in (mirrors or []):
        if m:
            cmd.append(m)
    proc = subprocess.run(cmd, capture_output=True, timeout=900)
    if proc.returncode != 0:
        err = proc.stderr.decode("utf-8", "replace").strip()
        raise IOError("aria2 退出码 %d: %s" % (proc.returncode, err[:200]))
    if not os.path.exists(dest):
        raise IOError("aria2 未生成目标文件")
    if expected_size and os.path.getsize(dest) != expected_size:
        raise IOError("下载大小不符: 期望 %d, 实际 %d"
                      % (expected_size, os.path.getsize(dest)))
    return dest


# ---------------------------------------------------------------------------
# 内置分段 / 单连接下载
# ---------------------------------------------------------------------------

def _open(url: str, timeout: int):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 CampusNet-AHU"})
    return urllib.request.urlopen(req, timeout=timeout)


def _head_length(url: str, timeout: int) -> int:
    """取 Content-Length; 取不到返回 -1。"""
    try:
        with _open(url, timeout) as r:
            return int(r.headers.get("Content-Length") or -1)
    except Exception:
        return -1


def _range_supported(url: str, timeout: int) -> bool:
    try:
        req = urllib.request.Request(url, headers={"Range": "bytes=0-0"})
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status == 206
    except Exception:
        return False


def _download_segments(url: str, part: str, total: int, progress) -> None:
    """按 SEGMENTS 段并发下载, 写入预分配的临时文件。"""
    done = [0]
    lock = threading.Lock()
    errors: list[Exception] = []
    threads = []
    seg = total // SEGMENTS

    def worker(start: int, end: int):
        try:
            req = urllib.request.Request(
                url, headers={"User-Agent": "Mozilla/5.0 CampusNet-AHU",
                              "Range": "bytes=%d-%d" % (start, end)})
            with urllib.request.urlopen(req, timeout=30) as r, open(part, "r+b") as f:
                f.seek(start)
                buf = r.read(65536)
                while buf:
                    f.write(buf)
                    with lock:
                        done[0] += len(buf)
                        if progress:
                            try:
                                progress(done[0], total)
                            except Exception:
                                pass
                    buf = r.read(65536)
        except Exception as e:
            errors.append(e)

    for i in range(SEGMENTS):
        start = i * seg
        end = total - 1 if i == SEGMENTS - 1 else start + seg - 1
        t = threading.Thread(target=worker, args=(start, end), daemon=True)
        t.start()
        threads.append(t)
    for t in threads:
        t.join()
    if errors:
        raise errors[0]


def _download_single(url: str, part: str, progress, timeout: int) -> None:
    with _open(url, timeout) as r:
        total = int(r.headers.get("Content-Length") or 0)
        done = 0
        with open(part, "wb") as f:
            while True:
                chunk = r.read(65536)
                if not chunk:
                    break
                f.write(chunk)
                done += len(chunk)
                if progress:
                    try:
                        progress(done, total)
                    except Exception:
                        pass


SEGMENT_MIN_BYTES = 1024 * 1024  # 小于 1MB 不走分段, 避免小文件退化出单字节请求


def _download_internal(url: str, dest: str, progress,
                       expected_size: int, timeout: int) -> str:
    part = dest + ".part"
    total = _head_length(url, timeout)
    use_range = total >= SEGMENT_MIN_BYTES and _range_supported(url, timeout)
    if use_range:
        # 预分配文件, 分段并发写
        with open(part, "wb") as f:
            f.truncate(total)
        _download_segments(url, part, total, progress)
    else:
        _download_single(url, part, progress, timeout)

    if expected_size and os.path.getsize(part) != expected_size:
        raise IOError("下载大小不符: 期望 %d, 实际 %d"
                      % (expected_size, os.path.getsize(part)))
    os.replace(part, dest)
    return dest


# ---------------------------------------------------------------------------
# 对外主接口
# ---------------------------------------------------------------------------

def download(url: str, dest: str, mirrors=None, progress=None,
             expected_size: int = 0, timeout: int = 15) -> str:
    """下载 url 到 dest; 优先可选 aria2, 否则内置分段/单连接; 镜像兜底。返回 dest。"""
    aria = find_aria2()
    if aria:
        try:
            return _download_aria2(aria, url, dest, mirrors, expected_size)
        except Exception:
            pass  # 回退内置引擎

    last_err: Exception | None = None
    attempts = [url] + [m for m in (mirrors or []) if m]
    for attempt_url in attempts:
        try:
            return _download_internal(attempt_url, dest, progress, expected_size, timeout)
        except Exception as e:
            last_err = e
            try:
                os.remove(dest + ".part")
            except OSError:
                pass
            continue
    raise last_err or IOError("下载失败")
