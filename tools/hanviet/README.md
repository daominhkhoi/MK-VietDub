# Bảng Hán Việt (`app/src/main/assets/hanviet.tsv`)

Dùng để đổi tên riêng tiếng Trung (pinyin trong bản dịch) sang âm Hán Việt.

Tạo lại bảng:

```bash
pip install pypinyin opencc-python-reimplemented   # lấy STCharacters.txt trong gói opencc
npm pack hanviet-pinyin-words && tar xzf hanviet-pinyin-words-*.tgz
node -e "import('./package/src/hanvietData.js').then(m=>require('fs').writeFileSync('hanviet.json', JSON.stringify(m.hanvietData)))"
python3 gen.py hanviet.json <đường-dẫn>/opencc/dictionary/STCharacters.txt ../../app/src/main/assets/hanviet.tsv
```

Nguồn dữ liệu:
- [hanviet-pinyin-words](https://github.com/ph0ngp/hanviet-pinyin-words) (MIT): âm Hán Việt theo pinyin.
- [pypinyin](https://github.com/mozillazg/python-pinyin) (MIT): pinyin của chữ giản thể.
- [OpenCC](https://github.com/BYVoid/OpenCC) (Apache-2.0): bảng giản thể → phồn thể.
