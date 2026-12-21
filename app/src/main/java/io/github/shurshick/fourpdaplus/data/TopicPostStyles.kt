package io.github.shurshick.fourpdaplus.data

internal const val TOPIC_POST_STYLES = """
.forum-post {
  background: var(--post-surface); border: 1px solid var(--post-line); border-radius: 10px;
  margin: 0 0 8px; overflow: hidden;
}
.post-header {
  display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center;
  gap: 4px; min-height: 46px; padding: 0 3px 0 12px;
  background: var(--post-header); border-bottom: 1px solid var(--post-line);
}
.post-meta { padding: 5px 0; line-height: 1.25 }
.post-meta > a, .post-meta > b {
  display: block; font-size: .96rem; font-weight: 700; color: inherit; text-decoration: none;
}
.post-meta > a:hover { text-decoration: underline }
.post-byline {
  display: flex; align-items: baseline; flex-wrap: wrap; gap: 1px 9px; margin-top: 2px;
  font-size: .77rem; color: var(--post-muted);
}
.post-byline small { font-size: inherit }
a.post-menu {
  display: grid; place-items: center; align-self: start; width: 44px; min-height: 44px;
  border-radius: 8px; color: var(--post-muted); font-size: 1.45rem; line-height: 1;
  text-decoration: none;
}
a.post-menu:focus-visible { outline-offset: -3px }
.post-text { padding: 9px 12px 10px; line-height: 1.55 }
.post-text > :first-child { margin-top: 0 }
.post-text > :last-child { margin-bottom: 0 }
.post-text p, .post-text ul, .post-text ol { margin-block: .5em }
.post-text a, .post-signature a { text-decoration: underline; text-underline-offset: .15em }
.post-text a[href*="/forum/dl/post/"] { font-weight: 650 }
.post-size-heading { font-size: 1.35em; line-height: 1.25 }
.post-size-large { font-size: 1.15em; line-height: 1.35 }
.post-size-small, .post-edit-note { font-size: .87em; color: var(--post-muted) }
.post-text img, .post-signature img { max-width: 100%; height: auto }
.post-text table { display: block; max-width: 100%; overflow-x: auto }
.post-text blockquote, .post-text details, .post-text pre {
  margin: .45em 0; padding: .35em .65em; background: var(--post-header);
  border-radius: 6px;
}
.post-text blockquote {
  border: 0; border-inline-start: 3px solid var(--post-quote); font-size: .93em;
}
.post-text blockquote > header { margin-bottom: .2em; font-size: .88em; font-weight: 650; color: var(--post-muted) }
.post-text details { border: 1px solid var(--post-line) }
.post-text summary { font-weight: 650 }
.post-text pre { overflow-x: auto; white-space: pre-wrap }
.post-signature {
  margin: 0 12px; padding: 6px 0 8px; border-top: 1px dashed var(--post-line);
  font-size: .79rem; line-height: 1.4; color: var(--post-muted);
}
.post-signature > small { display: block; margin-bottom: 1px; font-size: .72rem; font-weight: 650 }
"""
