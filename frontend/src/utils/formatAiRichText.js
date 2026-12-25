/**
 * AI 返回文本中常用 `**短语**` 表示加粗：先 HTML 转义防 XSS，再转为 <strong>，并去掉未成对的 **。
 */
export function escapeHtml(s) {
  if (s == null || s === '') return ''
  return String(s)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

/**
 * @param {string|null|undefined} text
 * @param {boolean} [nl2br=false] 是否将换行转为 <br/>
 */
export function formatAiRichText(text, nl2br = false) {
  if (text == null || text === '') return ''
  let s = escapeHtml(String(text))
  // 非贪婪匹配成对 **...**（支持跨行）
  s = s.replace(/\*\*([\s\S]+?)\*\*/g, '<strong>$1</strong>')
  // 去掉剩余未配对的星号，避免页面上露出 **
  s = s.replace(/\*\*/g, '')
  if (nl2br) s = s.replace(/\n/g, '<br/>')
  return s
}

/**
 * 问答助手专用：把常见 Markdown 输出转成干净的聊天富文本。
 * 处理标题、加粗、列表，并隐藏知识库片段编号（如【1】、【2】）。
 */
export function formatQaRichText(text) {
  if (text == null || text === '') return ''
  const raw = String(text)
    .replace(/【\s*\d+\s*】/g, '')
    .replace(/（\s*来源\s*\d+\s*）/g, '')
    .replace(/（\s*参考\s*\d+\s*）/g, '')
    .replace(/（\s*文档\s*\d+\s*）/g, '')
    .replace(/\(\s*source\s*\d+\s*\)/gi, '')
    .replace(/\(\s*(?:来源|参考|文档)\s*\d+\s*\)/g, '')
    .replace(/\[\s*\d+\s*]/g, '')
    .replace(/[（(]\s*[）)]/g, '')
    .replace(/[（(]\s*[,，;；:：、\s]*[）)]/g, '')
    .replace(/\r\n/g, '\n')

  const lines = raw.split('\n')
  const out = []
  let paragraph = []
  let listOpen = false

  const inline = (s) => {
    let v = escapeHtml(s || '').trim()
    v = v.replace(/\*\*([\s\S]+?)\*\*/g, '<strong>$1</strong>')
    v = v.replace(/`([^`]+?)`/g, '<code>$1</code>')
    v = v.replace(/\*\*/g, '')
    v = v.replace(/(^|[\s(])\*([^*\n]+?)\*/g, '$1<strong>$2</strong>')
    v = v.replace(/[（(]\s*[）)]/g, '')
    return v
  }

  const closeParagraph = () => {
    const text = paragraph.join(' ').trim()
    if (text) out.push(`<p>${inline(text)}</p>`)
    paragraph = []
  }

  const closeList = () => {
    if (listOpen) {
      out.push('</ul>')
      listOpen = false
    }
  }

  for (const line of lines) {
    const trimmed = line.trim()
    if (!trimmed) {
      closeParagraph()
      closeList()
      continue
    }

    const heading = trimmed.match(/^#{1,6}\s+(.+)$/)
    if (heading) {
      closeParagraph()
      closeList()
      out.push(`<h3>${inline(heading[1])}</h3>`)
      continue
    }

    const bullet = trimmed.match(/^[-*•]\s+(.+)$/)
    const ordered = trimmed.match(/^\d+[.)]\s+(.+)$/)
    if (bullet || ordered) {
      closeParagraph()
      if (!listOpen) {
        out.push('<ul>')
        listOpen = true
      }
      out.push(`<li>${inline((bullet || ordered)[1])}</li>`)
      continue
    }

    paragraph.push(trimmed)
  }

  closeParagraph()
  closeList()
  return out.join('')
}
