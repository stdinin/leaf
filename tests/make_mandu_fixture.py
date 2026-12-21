"""Builds the device-test sample: an export shaped like a real 慢读 file, plus what the app should make of it.

Writes tests/ManduDevice.fixture.md (the export) and tests/ManduDevice.expected.json (the expected outcome).
Five articles already have a body; the other twenty-nine only exist as annotations.
"""
from pathlib import Path
import json
SEP='---LEAF-MARK---'
COLOURS=['f7bc29','5fce92','6caafa','fc8897','f38d30','36bac7','ff0000','ffff00','800080']
def paragraph(*parts):return '<p>'+''.join(parts)+'</p>'
def answer(question,answer_id):return 'https://www.zhihu.com/question/%d/answer/%d'%(question,answer_id)
def column(post):return 'https://zhuanlan.zhihu.com/p/%d'%post
def plain(path):return 'https://www.example.com/'+path
def mark(text,note='',swatch=None,ink='',line='',located=True):
    """swatch: index into COLOURS, ink: text colour, line: underline style."""
    return {'text':text,'note':note,'swatch':swatch,'ink':ink,'line':line,'located':located}
first='先说结论：模型的效果主要取决于数据质量，而不是模型规模。'
repeat=first+'这句话值得反复强调。'
second='很多团队一上来就追求更大的模型，却忽略了<strong>训练数据的清洗与去重</strong>，结果再多的算力也换不来提升。'
third='一个常见的误区是把爬取到的网页直接入库。这些网页里充满导航栏、广告和重复段落。'
fourth='正确的做法是先做语言识别，再按质量打分，最后才进入训练集。'
energy='根据能量守恒，<span>\\(E=mc^2\\)</span>这一关系说明了质量和能量的等价性。'
ratio='数据配比同样重要<sup data-note="参考：Chinchilla 论文">1</sup>，某一类数据过多会让模型产生偏科。'
cleaning='在实际项目中，清洗环节往往消耗了 80％以上的时间，却最容易被低估。'
existing=[
 {'url':answer(290194582,489271677),'link':answer(290194582,489271677),'title':'大模型训练中数据为什么比算力重要',
  'html':paragraph(first)+paragraph(second)+paragraph(third)+paragraph(fourth)+paragraph(energy)+paragraph(repeat)+paragraph(ratio)+paragraph(cleaning),
  'marks':[
   mark(first,swatch=0),                                   # first of two identical sentences
   mark('很多团队一上来就追求更大的模型，却忽略了训练数据的清洗与去重，结果再多的算力也换不来提升','跨加粗',swatch=1),
   mark(third[3:-4]+'\n'+fourth[3:-4],'跨两段',swatch=2),  # two paragraphs
   mark('根据能量守恒，这一关系说明了质量和能量的等价性','中间有公式',swatch=3),
   mark(first,'第二次出现',swatch=4),                       # second of two identical sentences
   mark('数据配比同样重要，某一类数据过多会让模型产生偏科','中间有脚注',swatch=0),
   mark('在实际项目中，清洗环节往往消耗了 80%以上的时间','全角转半角，少了结尾',swatch=5),  # folded characters, shorter
   mark('这段文字在正文里并不存在，用来验证找不到的情况',located=False)]},
 {'url':column(26377629),'link':column(26377629)+'?utm_psn=1','title':'专栏：读书方法',
  'html':paragraph('读书不是为了记住每一句话，而是为了在需要的时候知道去哪里找。')+paragraph('做笔记的价值在于用自己的话重写一遍。')+paragraph('重读比新读更重要。'),
  'marks':[mark('读书不是为了记住每一句话，而是为了在需要的时候知道去哪里找',swatch=0),
           mark('做笔记的价值在于用自己的话重写一遍。',swatch=3),
           mark('重读比新读更重要',swatch=2)]},
 {'url':answer(1,3),'link':'http://www.zhihu.com/answer/3?utm_source=x','title':'只有一条摘录的回答',
  'html':paragraph('短回答的正文。')+paragraph('第二段。'),
  'marks':[mark('短回答的正文','这条有笔记',swatch=1),mark('','只有笔记，没有摘录',swatch=4,located=False)]},
 {'url':answer(10,20),'link':answer(10,20)+'?utm_source=wechat&utm_medium=social','title':'带追踪参数的链接',
  'html':paragraph('参数不同，文章相同。')+paragraph('第二段文字。'),
  'marks':[mark('参数不同，文章相同',swatch=0),mark('第二段文字',swatch=5,line='wavy')]},
 {'url':plain('a/1'),'link':'http://example.com/a/1?utm_source=x#top','title':'http、www 和井号都不影响配对',
  'html':paragraph('通用网站的文章。')+paragraph('第二段文字。'),
  'marks':[mark('通用网站的文章'),mark('第二段文字',ink='ff0000ff',line='dashed')]}]
titles=['注意力机制的直观理解','为什么缓存这么难','写给新手的 Vim 指南','读论文的三个习惯','如何做技术分享','关于睡眠的十个误解',
 '从零理解傅里叶变换','一次失败的求职复盘','城市漫步路线推荐','咖啡萃取的变量','分布式系统中的时钟','英语精读的方法',
 '独立开发者的一年','机器学习的数学基础','怎样写好 commit message','跑步伤膝盖吗','知识管理的工具与实践','芯片制造有多难',
 '读《置身事内》笔记','前端状态管理对比','怎样挑选显示器','深海生物的生存策略','代码评审的礼仪','远程工作的边界感',
 '古典音乐入门曲目','从绘画看宋朝','内存泄漏排查记','习惯形成的科学','一个人旅行的安全须知']
pending=[]
for i,title in enumerate(titles):
    url=answer(200000+i*7,900000+i*13) if i%4 else plain('notes/%d'%i)
    marks=[mark('这是第 %d 篇文章里的第 %d 条摘录，正文还没有保存。'%(i+1,k+1),'这是第 %d 条笔记'%(k+1) if (i+k)%5==0 else '',
               swatch=k%6,line='solid' if k%3==0 else '') for k in range(4 if i<14 else 3)]
    pending.append({'url':url,'link':url,'title':title,'marks':marks})
def record(article,note,number,close=True):
    year,month,day=2024+number%2,1+number%12,1+number%28
    hour,minute,second=number%24,number%60,number*7%60
    created='%04d-%02d-%02d %02d:%02d:%02d'%(year,month,day,hour,minute,second)
    colour=COLOURS[note['swatch']] if note['swatch'] is not None else ''
    return ('[[LEAF-MARK-V1]]\nTITLE=%s\nLINK=%s\nCREATED=%s\nYEAR=%04d\nMONTH=%02d\nDAY=%02d\nHOUR=%02d\nMINUTE=%02d\nSECOND=%02d\n'
            'COLOR=%s\nBGCOLOR=%s\nTEXTCOLOR=%s\nUNDERLINE=%s\n[[TEXT]]\n%s\n[[NOTE]]\n%s\n%s'
           )%(article['title'],article['link'],created,year,month,day,hour,minute,second,colour,
              colour+'%02x'%(0x10+number%4*0x20) if colour else '',note['ink'],note['line'],note['text'],note['note'],
              '[[END-LEAF-MARK]]\n' if close else '')
number=0
records=[]
for article in existing+pending:
    for note in article['marks']:
        number+=1
        # The fourth record lost its end marker. The text and note are complete all the same.
        records.append(record(article,note,number,close=number!=4))
        if number==20:records.append(record({'title':'空记录','link':plain('empty/1')},mark(''),0))
text='# 慢读 标注导出 2026-12-13 23:10\n\n'+(SEP+'\n').join(records)
# A byte-order mark and Windows line endings, as written by the exporter.
Path('tests','ManduDevice.fixture.md').write_bytes(b'\xef\xbb\xbf'+text.replace('\n','\r\n').encode('utf-8'))
notes=[r for r in records if '空记录' not in r]
expected={
 'total':number,'articles':len(existing)+len(pending),
 'withNote':sum(1 for r in notes if r.split('[[NOTE]]\n')[1].split('[[END-LEAF-MARK]]')[0].strip()),
 'existing':[{'url':a['url'],'marks':len(a['marks']),'located':sum(1 for m in a['marks'] if m['located'])} for a in existing],
 'pending':[a['url'] for a in pending],
 'attach':{'url':pending[0]['url'],'marks':len(pending[0]['marks'])},
 'bodies':[{'url':a['url'],'title':a['title'],'html':a['html']} for a in existing]}
Path('tests','ManduDevice.expected.json').write_text(json.dumps(expected,ensure_ascii=False,indent=1),encoding='utf-8')
print('records',number,'articles',expected['articles'],'with a note',expected['withNote'],
      'existing marks',sum(a['marks'] for a in expected['existing']),'located',sum(a['located'] for a in expected['existing']))
