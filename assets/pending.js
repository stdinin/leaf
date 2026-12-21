// Classify the result of extract.js without passing page scripts or HTML to the reader on failure.
(data=>{
 if(!data)return {blocked:'未识别到正文'}
 const hard=(data.blocked||'').trim()
 if(hard)return {blocked:hard}
 if(!data.html||!(data.title||'').trim()||!Array.isArray(data.images))return {blocked:'缺少标题或正文'}
 const html=String(data.html)
 const len=Math.min(Number(data.length)||0,html.length)
 const wall=/请先登录|完成安全验证|访问异常|环境异常|登录后查看|操作过于频繁|付费阅读|订阅后可读|扫码登录|访问过于频繁|文章已被删除|仅支持在小红书\s*APP|你访问的页面不见了|当前笔记暂时无法浏览|笔记不见了|just a moment|access denied|sign in to continue|log in to continue|verify you are human|checking your browser|enable javascript and cookies|attention required!\s*\|\s*cloudflare/i
 const titleWall=/^(?:just a moment|access denied|attention required|403 forbidden|sign in to continue|log in to continue)\b/i
 const title=(data.title||'').trim(),preview=data.preview||html.replace(/<[^>]+>/g,' ').slice(0,200)
 if(titleWall.test(title)||(wall.test(title+'\n'+preview)&&len<500))return {blocked:'需确认网页内容或登录'}
 const hasImg=data.images.length>0
 const warn=(data.warning||'').trim()
 const hardWarn=/登录|验证|异常|受限|删除|封禁|仅支持.*APP|不存在|页面不见|access denied|just a moment|sign in|captcha/i
 if(warn&&(hardWarn.test(warn)||!(len>=120||(len>=20&&hasImg))))return {blocked:warn}
 if(len<20||(len<40&&!hasImg))return {blocked:'正文过短，请核对'}
 if(data.strategy==='通用提取'&&!(len>=120||(len>=30&&hasImg)))return {blocked:'正文过短，请核对'}
 return data
})
