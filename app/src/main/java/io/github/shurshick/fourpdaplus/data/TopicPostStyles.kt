package io.github.shurshick.fourpdaplus.data

internal const val TOPIC_POST_STYLES = """
.forum-post {
  background: var(--post-surface); border-radius: 10px;
  margin: 0 0 10px; overflow: hidden; border: 1px solid var(--post-line);
}
.post-header {
  display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center;
  gap: 4px; min-height: 54px; padding: 1px 3px 1px 8px;
  background: var(--post-header); border-bottom: 1px solid var(--post-line);
}
.post-meta { display: flex; align-items: center; gap: 7px; min-width: 0; line-height: 1.25 }
a.post-avatar {
  display: grid; place-items: center; flex: 0 0 48px; min-height: 48px;
  color: inherit; text-decoration: none;
}
.post-portrait {
  position: relative; display: grid; place-items: center; width: 40px; height: 40px;
  border-radius: 50%; overflow: hidden; background: var(--post-surface);
  box-shadow: inset 0 0 0 1px var(--post-line); color: var(--post-muted);
  font-size: .85rem; font-weight: 700;
}
.post-portrait img {
  position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover;
}
.post-author-details { flex: 1 1 auto; min-width: 0; padding: 5px 0 5px 7px }
.post-avatar + .post-author-details { padding-left: 0 }
.post-author-details > a, .post-author-details > b {
  display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  font-size: 1.04rem; font-weight: 700; color: inherit; text-decoration: none;
}
.post-author-details > a:hover { text-decoration: underline }
.post-rank { display: block; font-size: .75rem; color: var(--post-muted); margin: 2px 0 1px }
a.post-avatar:focus-visible, .post-author-details > a:focus-visible { outline-offset: -2px }
.post-byline {
  display: flex; align-items: baseline; flex-wrap: wrap; gap: 1px 9px; margin-top: 2px;
  font-size: .77rem; color: var(--post-muted);
}
.post-byline small { font-size: inherit }
a.post-reputation {
  padding: 0 4px; border-radius: 4px; background: var(--post-surface); white-space: nowrap;
  font-weight: 600; font-variant-numeric: tabular-nums; text-decoration: none;
}
a.post-menu {
  display: grid; place-items: center; align-self: start; width: 44px; min-height: 48px;
  border-radius: 8px; color: var(--post-muted); font-size: 1.45rem; line-height: 1;
  text-decoration: none;
}
a.post-menu:focus-visible { outline-offset: -3px }
.post-text { padding: 12px; line-height: 1.52 }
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
  border: 0; border-inline-start: 3px solid var(--post-quote); font-size: .94em;
  background: color-mix(in srgb, var(--post-quote) 9%, var(--post-surface));
}
.post-text blockquote > header {
  margin-bottom: .35em; font-size: .88em; font-weight: 700; color: var(--post-quote);
}
.post-text blockquote > header a { font-weight: inherit }
.post-text details { border: 0; border-radius: 9px; padding: .65em .8em }
.post-text summary { font-weight: 650 }
.post-text pre { overflow-x: auto; white-space: pre-wrap }
.post-actions { display: flex; flex-wrap: wrap; justify-content: space-between; padding: 0 3px; border-top: 1px solid var(--post-line) }
.post-actions a {
  display: inline-flex; align-items: center; justify-content: center; flex: 1 0 auto; min-height: 48px; padding: 0 5px;
  font-size: .82rem; font-weight: 650; text-decoration: none; border-radius: 6px;
}
.post-actions a[href*="fp_down="] { color: var(--post-down, inherit) }
.post-actions a[href*="fp_nick="] { color: var(--post-muted) }
.post-actions a:last-child { font-weight: 750 }
.post-actions a:active { background: var(--post-header) }
.post-actions a:focus-visible { outline-offset: -3px }
.post-signature {
  margin: 0 12px; padding: 6px 0 8px; border-top: 1px dashed var(--post-line);
  font-size: .79rem; line-height: 1.4; color: var(--post-muted);
}
.post-signature details { margin: 0; padding: 3px 0 0; border: 0; background: transparent }
.post-signature summary { margin-bottom: 2px; font-weight: 650 }
"""
