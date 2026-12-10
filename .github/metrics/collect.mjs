// 저장소 지표를 하루 한 번 모아 `metrics` 브랜치에 쌓는다 (.github/workflows/metrics.yml).
//
//   node .github/metrics/collect.mjs <출력 디렉토리>
//
// GH_TOKEN      — 기본 토큰. 저장소 · 이슈 · 릴리스 · CI 를 읽는다.
// TRAFFIC_TOKEN — 선택. 방문 · 클론 · 유입 경로는 GITHUB_TOKEN 으로 읽을 수 없다(403).
//                 없으면 그 항목만 비우고 나머지는 모은다.
//
// ⚠️ GitHub 는 트래픽을 **14일치만** 보관한다. 매일 모아 CSV 에 날짜별로 합쳐 두지 않으면
// 2주 전 숫자는 영영 사라진다 — 이 수집기가 존재하는 이유의 절반이다.

import { mkdirSync, readFileSync, writeFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';

const outDir = process.argv[2];
if (!outDir) throw new Error('출력 디렉토리를 인자로 준다');
const repoSlug = process.env.GITHUB_REPOSITORY ?? 'ZANNABI-LAB/swapve';
const today = new Date().toISOString().slice(0, 10);

// AI 도구에서 넘어온 유입. 홍보 · AI 친화 작업의 효과를 이 숫자로 본다.
const AI_REFERRERS = ['chatgpt.com', 'chat.openai.com', 'claude.ai', 'perplexity.ai', 'gemini.google.com',
  'copilot.microsoft.com', 'phind.com', 'you.com', 'kagi.com'];

async function gh(path, token = process.env.GH_TOKEN) {
  const res = await fetch(`https://api.github.com${path}`, {
    headers: {
      Authorization: `Bearer ${token}`,
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
    },
  });
  if (!res.ok) throw new Error(`${path} → ${res.status}`);
  return res.json();
}

async function pages(path, max = 5) {
  const all = [];
  for (let page = 1; page <= max; page++) {
    const sep = path.includes('?') ? '&' : '?';
    const items = await gh(`${path}${sep}per_page=100&page=${page}`);
    all.push(...items);
    if (items.length < 100) break;
  }
  return all;
}

const daysSince = (iso) => (iso ? Math.floor((Date.now() - Date.parse(iso)) / 86_400_000) : null);
const repo = `/repos/${repoSlug}`;

// ⚠️ 트래픽이 실패해도 나머지는 모은다. 토큰은 만료되고(최대 1년) 권한은 바뀐다 —
// 그날 하루치 트래픽 때문에 스타 · CI · 참여 지표까지 끊기면 잃는 것이 더 크다.
// 실패는 Actions 경고로 남기고 요약에도 적는다. 조용히 비어 있으면 아무도 모른다.
let trafficError = null;

async function collectTraffic() {
  const token = process.env.TRAFFIC_TOKEN;
  if (!token) return null;
  try {
    const [views, clones, referrers, paths] = await Promise.all([
      gh(`${repo}/traffic/views`, token),
      gh(`${repo}/traffic/clones`, token),
      gh(`${repo}/traffic/popular/referrers`, token),
      gh(`${repo}/traffic/popular/paths`, token),
    ]);
    return { views, clones, referrers, paths };
  } catch (e) {
    trafficError = e.message;
    console.log(`::warning::트래픽 수집 실패 — METRICS_TOKEN 의 만료 · 권한을 확인한다 (${e.message})`);
    return null;
  }
}

async function main() {
  const [info, issues, releases, ciRuns, traffic] = await Promise.all([
    gh(repo),
    pages(`${repo}/issues?state=all`),
    pages(`${repo}/releases`, 1),
    gh(`${repo}/actions/workflows/ci.yml/runs?branch=main&status=completed&per_page=30`),
    collectTraffic(),
  ]);
  const lastCommit = (await gh(`${repo}/commits?sha=${info.default_branch}&per_page=1`))[0];

  // 외부 참여 — 저장소 구성원과 봇을 뺀 사람이 연 이슈 · PR.
  const insiders = new Set(['OWNER', 'MEMBER', 'COLLABORATOR']);
  const external = issues.filter((i) => !insiders.has(i.author_association) && i.user?.type !== 'Bot');
  const recent = (i) => daysSince(i.created_at) < 7;

  const runs = ciRuns.workflow_runs ?? [];
  const openPrs = issues.filter((i) => i.pull_request && i.state === 'open');

  const referrers = traffic?.referrers ?? [];
  const aiReferrers = referrers.filter((r) => AI_REFERRERS.some((d) => r.referrer.includes(d)));

  const snapshot = {
    date: today,
    interest: { stars: info.stargazers_count, forks: info.forks_count, watchers: info.subscribers_count },
    reach: traffic && {
      views14d: traffic.views.count, viewUniques14d: traffic.views.uniques,
      clones14d: traffic.clones.count, cloneUniques14d: traffic.clones.uniques,
      aiReferralViews14d: aiReferrers.reduce((n, r) => n + r.count, 0),
    },
    adoption: {
      releaseAssetDownloads: releases.flatMap((r) => r.assets).reduce((n, a) => n + a.download_count, 0),
      byRelease: Object.fromEntries(releases.map((r) => [r.tag_name, r.assets.reduce((n, a) => n + a.download_count, 0)])),
    },
    engagement: {
      externalIssues: external.filter((i) => !i.pull_request).length,
      externalPrs: external.filter((i) => i.pull_request).length,
      externalOpened7d: external.filter(recent).length,
    },
    health: {
      daysSinceLastCommit: daysSince(lastCommit?.commit.committer.date),
      daysSinceLastRelease: daysSince(releases[0]?.published_at),
      latestRelease: releases[0]?.tag_name ?? null,
      ciSuccessRate30: runs.length ? +(runs.filter((r) => r.conclusion === 'success').length / runs.length).toFixed(2) : null,
      openIssues: issues.filter((i) => !i.pull_request && i.state === 'open').length,
      openPrs: openPrs.length,
      openDependabotPrs: openPrs.filter((i) => i.user?.login === 'dependabot[bot]').length,
    },
  };

  mkdirSync(join(outDir, 'snapshots'), { recursive: true });
  writeFileSync(join(outDir, 'snapshots', `${today}.json`), JSON.stringify(snapshot, null, 2) + '\n');

  if (traffic) {
    mergeDaily(join(outDir, 'traffic-views.csv'), traffic.views.views);
    mergeDaily(join(outDir, 'traffic-clones.csv'), traffic.clones.clones);
    appendRows(join(outDir, 'referrers.csv'), 'collected,referrer,count,uniques,ai',
      referrers.map((r) => [today, r.referrer, r.count, r.uniques, aiReferrers.includes(r)].join(',')));
  }

  writeFileSync(join(outDir, 'README.md'), summary(snapshot, readSnapshot(outDir, 7)));
  console.log(JSON.stringify(snapshot, null, 2));
}

// 날짜별 행을 합친다. 같은 날짜는 새 값으로 덮는다 — 오늘 행은 하루가 끝나기 전이라 덜 찼다.
function mergeDaily(file, entries) {
  const rows = new Map();
  if (existsSync(file)) {
    for (const line of readFileSync(file, 'utf8').trim().split('\n').slice(1)) rows.set(line.split(',')[0], line);
  }
  for (const e of entries) rows.set(e.timestamp.slice(0, 10), `${e.timestamp.slice(0, 10)},${e.count},${e.uniques}`);
  const body = [...rows.keys()].sort().map((k) => rows.get(k));
  writeFileSync(file, ['date,count,uniques', ...body].join('\n') + '\n');
}

function appendRows(file, header, lines) {
  const existing = existsSync(file) ? readFileSync(file, 'utf8').trim().split('\n').slice(1) : [];
  const kept = existing.filter((l) => !l.startsWith(`${today},`));
  writeFileSync(file, [header, ...kept, ...lines].join('\n') + '\n');
}

function readSnapshot(dir, daysAgo) {
  const d = new Date(Date.now() - daysAgo * 86_400_000).toISOString().slice(0, 10);
  const f = join(dir, 'snapshots', `${d}.json`);
  return existsSync(f) ? JSON.parse(readFileSync(f, 'utf8')) : null;
}

function summary(now, weekAgo) {
  const row = (label, path) => {
    const get = (s) => path.split('.').reduce((o, k) => o?.[k], s);
    const v = get(now);
    const p = weekAgo ? get(weekAgo) : undefined;
    const delta = typeof v === 'number' && typeof p === 'number' ? ` (${v - p >= 0 ? '+' : ''}${v - p})` : '';
    return `| ${label} | ${v ?? '—'}${delta} |`;
  };
  return `# ${repoSlug} metrics

${now.date} 기준. 괄호는 7일 전 대비. 수집: \`.github/workflows/metrics.yml\` (main 브랜치)

| 지표 | 값 |
|---|---|
${row('Stars', 'interest.stars')}
${row('Forks', 'interest.forks')}
${row('Watchers', 'interest.watchers')}
${row('Views (14d)', 'reach.views14d')}
${row('Unique visitors (14d)', 'reach.viewUniques14d')}
${row('Clones (14d)', 'reach.clones14d')}
${row('AI referral views (14d)', 'reach.aiReferralViews14d')}
${row('Release zip downloads', 'adoption.releaseAssetDownloads')}
${row('External issues', 'engagement.externalIssues')}
${row('External PRs', 'engagement.externalPrs')}
${row('External opened (7d)', 'engagement.externalOpened7d')}
${row('Days since last commit', 'health.daysSinceLastCommit')}
${row('Days since last release', 'health.daysSinceLastRelease')}
${row('CI success rate (last 30)', 'health.ciSuccessRate30')}
${row('Open Dependabot PRs', 'health.openDependabotPrs')}

${trafficError ? `> ⚠️ **트래픽 수집 실패** — \`METRICS_TOKEN\` 의 만료 · 권한을 확인한다 (${trafficError})\n` : ''}
Maven Central 다운로드는 API 가 없어 여기 없다 — Central Portal 의 통계 화면에서 본다.
일별 원자료: \`traffic-views.csv\` · \`traffic-clones.csv\` · \`referrers.csv\` · \`snapshots/\`
`;
}

await main();
