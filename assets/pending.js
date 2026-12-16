// Classify the result of extract.js without passing page scripts or HTML to the reader on failure.
(data=>{
 if(!data)return {blocked:'未识别到正文'}
 const issue=(data.blocked||data.warning||'').trim()
 if(issue)return {blocked:issue}
 if(!data.html||!(data.title||'').trim()||!Array.isArray(data.images))return {blocked:'缺少标题或正文'}
 const teaser=/请先登录|完成安全验证|访问异常|环境异常|登录后查看|操作过于频繁|付费阅读|订阅后可读|扫码登录|访问过于频繁|文章已被删除/
 if(teaser.test(data.preview||'')&&data.length<500)return {blocked:'需确认网页内容或登录'}
 if(data.length<(data.strategy==='通用提取'?300:25)&&!(data.images.length&&data.strategy!=='通用提取'&&data.length>=5))
   return {blocked:'正文过短，请核对'}
 return data
})
