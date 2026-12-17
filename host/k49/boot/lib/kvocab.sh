# Kindle 原生查过的生词（R2 统一生词本）：Kindle 把查词记录存在用户存储的 system/vocabulary/vocab.db（SQLite，WORDS / LOOKUPS / BOOK_INFO）。
# Android 看不到 system/，这里只读地拷一份到 Android 的 /sdcard/VeraDroid/.kindle-vocab.db，桌面的生词本（Vocab.java）合进去。
# 绝不写 Kindle 的 vocab.db；没变（大小和修改时间都一样）就不拷。开机后、每次从 Kindle 回来时各在后台调一次。
kvocab_sync() {
    kv_src=
    for kv_f in /mnt/base-us/system/vocabulary/vocab.db /mnt/us/system/vocabulary/vocab.db; do [ -s "$kv_f" ] && { kv_src=$kv_f; break; }; done
    [ -n "$kv_src" ] || return 0
    kv_dir=$SYS/data/media/0/VeraDroid
    [ -d "$SYS/data/media/0" ] || return 0
    mkdir -p "$kv_dir" 2>/dev/null || return 0
    chmod 777 "$kv_dir" 2>/dev/null   # 宿主（root，umask 077）新建的文件夹 Android 里的桌面进不去
    kv_dst=$kv_dir/.kindle-vocab.db
    kv_sig="$(stat -c '%s %Y' "$kv_src" 2>/dev/null) $(stat -c '%s %Y' "$kv_src-wal" 2>/dev/null)"
    [ -f "$kv_dst" ] && [ "$(cat "$W/kvocab.sig" 2>/dev/null)" = "$kv_sig" ] && return 0
    # WAL 模式时最新的查词可能还在 -wal 里：一起拷，Android 打开时自己合进来
    cp "$kv_src" "$kv_dst.tmp" 2>/dev/null || { rm -f "$kv_dst.tmp"; return 0; }
    rm -f "$kv_dst-wal" "$kv_dst-shm" "$kv_dst-journal"
    [ -s "$kv_src-wal" ] && cp "$kv_src-wal" "$kv_dst-wal" 2>/dev/null && chmod 666 "$kv_dst-wal" 2>/dev/null
    chmod 666 "$kv_dst.tmp" 2>/dev/null; mv -f "$kv_dst.tmp" "$kv_dst"
    echo "$kv_sig" > "$W/kvocab.sig"
    t "vocab: copied the Kindle's vocab.db for the word list ($(stat -c %s "$kv_dst" 2>/dev/null) bytes)"
    return 0
}
