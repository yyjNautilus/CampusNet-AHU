# -*- coding: utf-8 -*-
"""
热点优先 + 更新检查 单元测试
mock 掉 netsh / 联网, 只验证判定逻辑与配置读写, 不访问真实网络。
"""
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import campus_net as cn

RESULTS = []


def check(name, cond, detail=""):
    RESULTS.append((name, bool(cond)))
    print("%s - %s %s" % ("PASS" if cond else "FAIL", name, detail))


def make_engine(**kw):
    c = cn.Config()
    c.hotspot_enabled = kw.get("hotspot_enabled", False)
    c.hotspot_ssid = kw.get("hotspot_ssid", "")
    c.hotspot_bssid = kw.get("hotspot_bssid", "")
    c.hotspot_security = kw.get("hotspot_security", "wpa2psk")
    c.hotspot_key = kw.get("hotspot_key", "")
    c.update_enabled = kw.get("update_enabled", True)
    c.update_interval_days = kw.get("update_interval_days", 2)
    return cn.Engine(c)


def main():
    # 1. MAC 归一化
    check("normalize_mac 去分隔符并大写",
          cn.normalize_mac("aa-bb-CC:dd ee ff") == "AABBCCDDEEFF")
    check("normalize_mac 空值", cn.normalize_mac("") == "")

    # 2. 版本号比较
    check("v1.3.0 > 1.2.3",
          cn._version_tuple("v1.3.0") > cn._version_tuple("1.2.3"))
    check("1.2.3 == 1.2.3",
          cn._version_tuple("1.2.3") == cn._version_tuple("1,2,3".replace(",", ".")))
    check("无法解析的版本 -> (0,0,0)", cn._version_tuple("abc") == (0, 0, 0))

    # 3. 配置读写回环: [hotspot] / [update]
    c = cn.Config()
    c.hotspot_enabled = True
    c.hotspot_ssid = "MyiPhone"
    c.hotspot_bssid = "aa-bb-cc-dd-ee-01"
    c.hotspot_security = "wpa3psk"
    c.hotspot_key = "secret123"
    c.update_enabled = True
    c.update_interval_days = 7
    fd, path = tempfile.mkstemp(suffix=".ini")
    os.close(fd)
    try:
        c.save(path)
        c2 = cn.Config.load(path)
        check("配置回环: hotspot_enabled", c2.hotspot_enabled is True)
        check("配置回环: hotspot_ssid", c2.hotspot_ssid == "MyiPhone")
        check("配置回环: hotspot_bssid 原样保存",
              c2.hotspot_bssid == "aa-bb-cc-dd-ee-01")
        check("配置回环: hotspot_security", c2.hotspot_security == "wpa3psk")
        check("配置回环: hotspot_key", c2.hotspot_key == "secret123")
        check("配置回环: update_enabled", c2.update_enabled is True)
        check("配置回环: update_interval_days", c2.update_interval_days == 7)
    finally:
        os.remove(path)

    # 4. _hotspot_tick: 未启用 -> 不干预
    eng = make_engine(hotspot_enabled=False, hotspot_ssid="MyiPhone")
    check("未启用热点优先 -> 返回 False",
          eng._hotspot_tick("其他WiFi", ["MyiPhone", "ahu.portal"], False) is False)

    # 5. _hotspot_tick: 热点可见且未连接 -> 优先连接
    calls = []
    orig_connect, orig_ensure = cn.wifi_connect, cn.hotspot_ensure_profile
    cn.wifi_connect = lambda s: calls.append(("connect", s)) or True
    cn.hotspot_ensure_profile = lambda cfg: calls.append(("ensure", cfg.hotspot_ssid)) or True
    try:
        eng = make_engine(hotspot_enabled=True, hotspot_ssid="MyiPhone")
        ret = eng._hotspot_tick("其他WiFi", ["MyiPhone", "ahu.portal"], False)
        check("热点可见 -> 返回 True(已处理)", ret is True)
        check("热点可见 -> 调用了连接", ("connect", "MyiPhone") in calls)
    finally:
        cn.wifi_connect, cn.hotspot_ensure_profile = orig_connect, orig_ensure

    # 6. _hotspot_tick: 已在热点上且能上网 -> 保持不动
    eng = make_engine(hotspot_enabled=True, hotspot_ssid="MyiPhone")
    check("已在热点且联网 -> True(不重连)",
          eng._hotspot_tick("MyiPhone", ["MyiPhone"], online=True) is True)

    # 7. _hotspot_tick: 已在热点但无网 -> 放行给校园网逻辑
    eng = make_engine(hotspot_enabled=True, hotspot_ssid="MyiPhone")
    check("热点无网 -> False(放行)",
          eng._hotspot_tick("MyiPhone", ["MyiPhone"], online=False) is False)

    # 8. BSSID 绑定: 同名但 MAC 不符 -> 不连
    orig_bssids, orig_cur = cn.wifi_visible_bssids, cn.wifi_current_bssid
    cn.wifi_visible_bssids = lambda: {"MyiPhone": ["AABBCCDDEEFF99"]}
    cn.wifi_current_bssid = lambda: None
    try:
        eng = make_engine(hotspot_enabled=True, hotspot_ssid="MyiPhone",
                          hotspot_bssid="AA-BB-CC-DD-EE-01")
        ret = eng._hotspot_tick("其他WiFi", ["MyiPhone"], False)
        check("BSSID 不符 -> 不连接(返回 False)", ret is False)
    finally:
        cn.wifi_visible_bssids, cn.wifi_current_bssid = orig_bssids, orig_cur

    # 9. BSSID 绑定: MAC 一致 -> 连接
    cn.wifi_visible_bssids = lambda: {"MyiPhone": ["AABBCCDDEE01"]}
    cn.wifi_current_bssid = lambda: None
    calls2 = []
    cn.wifi_connect = lambda s: calls2.append(s) or True
    cn.hotspot_ensure_profile = lambda cfg: True
    try:
        eng = make_engine(hotspot_enabled=True, hotspot_ssid="MyiPhone",
                          hotspot_bssid="aa-bb-cc-dd-ee-01")
        ret = eng._hotspot_tick("其他WiFi", ["MyiPhone"], False)
        check("BSSID 一致 -> 连接热点", ret is True and calls2 == ["MyiPhone"])
    finally:
        cn.wifi_visible_bssids, cn.wifi_current_bssid = orig_bssids, orig_cur
        cn.wifi_connect, cn.hotspot_ensure_profile = orig_connect, orig_ensure

    # 10. _stored_update: 新版本提示 / 无新版本
    check("存储的新版本被识别",
          cn.Engine._stored_update({"latest": "v9.9.9", "latest_url": "http://x"})
          == ("v9.9.9", "http://x"))
    check("旧版本不提示",
          cn.Engine._stored_update({"latest": "v0.0.1"}) is None)

    failed = [n for n, ok in RESULTS if not ok]
    print("-" * 50)
    print("总计 %d 项, 失败 %d 项" % (len(RESULTS), len(failed)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
