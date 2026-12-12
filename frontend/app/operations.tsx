"use client";
import { useState } from "react";
import { CodeXml, Download, GitBranch, Link2, RefreshCw, Save, Upload } from "lucide-react";
import { api, checkStatus, date, deliverableTypes, num, query, write, type ActivityResult, type Check,
  type Deliverable, type Evidence, type Job, type Repository, type SchoolClass, type SourceResult, type TechnologyEvidence, type SourceInventory, type Team } from "./api";
import { YeasCriterionDetails, type YeasCatalog } from "./standards";
import type { Runner } from "./directory";
import { Badge, Chart, chartBlue, Empty, ErrorNote, External, Field, Form, Panel, useData } from "./ui";

type Controls={ canWrite:boolean;run:Runner;pending:boolean };

export function Documents({ team,school,canWrite,run,pending }: Controls & { team:Team;school:SchoolClass }) {
  const evidence=useData<Evidence[]>(query("/evidence",{teamId:team.id}));
  const files=useData<Deliverable[]>(query("/deliverables",{teamId:team.id}));
  const checks=useData<Check[]>(school.rubric_id ? query("/deliverable-checks",{teamId:team.id,rubricId:school.rubric_id}) : null,60_000);
  const yeas=useData<YeasCatalog>(school.rubric_id?query("/yeas/catalog",{classId:school.id}):null);
  const [edits,setEdits]=useState<Record<string,{status:string;note:string}>>({});
  const [category,setCategory]=useState("REQUIREMENTS");
  const [reviewId,setReviewId]=useState<number|null>(null);
  const review=useData<{document:{status:string;text:string;truncated:boolean};matches:{code:string;name:string}[]}>(
    reviewId && school.rubric_id ? query(`/deliverables/${reviewId}/content-review`,{rubricId:school.rubric_id}) : null);
  const reviewStatus:Record<string,string>={NO_ATTACHMENT:"添付ファイルがありません",UNSUPPORTED:"文字抽出の対象外の形式です",
    NO_TEXT:"テキストを抽出できませんでした",UNREADABLE:"文書を読み取れませんでした",RESTRICTED:"文書側で文字抽出が制限されています",
    TOO_LARGE:"5 MBを超える文書は文字抽出の対象外です"};
  function editCheck(check:Check,change:Partial<{status:string;note:string}>) {
    setEdits(previous=>({...previous,[check.code]:{...(previous[check.code]??{status:check.status,note:check.note}),...change}}));
  }
  function clearChecks(codes:string[]) {
    setEdits(previous=>Object.fromEntries(Object.entries(previous).filter(([code])=>!codes.includes(code))));
  }
  return <><ErrorNote error={evidence.error ?? files.error ?? checks.error ?? review.error ?? yeas.error}/>
    <div className="two-columns"><Panel title="提出物一覧" detail={team.name}>
      {files.data?.length ? files.data.map(file => <div className="list-item" key={file.id}><div><strong>{file.title}</strong>
        <p>{deliverableTypes[file.category]} · {file.submitted_at ? new Intl.DateTimeFormat("sv-SE",{timeZone:"Asia/Tokyo",year:"numeric",month:"2-digit",day:"2-digit",hour:"2-digit",minute:"2-digit"}).format(new Date(file.submitted_at)).replaceAll("-","/") : "提出日時未記録"}</p>
        <div className="actions"><External url={file.source_url}>{file.source_url ? "参照リンク" : ""}</External>
          {file.file_name && <a className="link" href={`/api/v1/deliverables/${file.id}/download`}><Download size={14}/>{file.file_name}</a>}
          {file.file_name && school.rubric_id && <button className="button secondary small" onClick={()=>setReviewId(file.id)}>文書内容を確認</button>}
          {canWrite && <button className="button danger small" disabled={pending} aria-label={file.title+"を削除"} onClick={()=>{
            if (!window.confirm(`「${file.title}」と添付ファイル、対応する評価証拠を削除しますか？ チェックリストの確認記録は保持します。`)) return;
            void run(async()=>{
              await api(`/deliverables/${file.id}`,{method:"DELETE"});
              if (reviewId===file.id) setReviewId(null);
            },"提出物を削除しました。");
          }}>削除</button>}</div></div></div>) :
        <Empty title="提出物がありません"/>}
    </Panel><Panel title="評価証拠" detail="提出物は登録すると評価証拠の選択肢に表示されます。">
      {evidence.data?.length ? evidence.data.map(record => <div className="list-item" key={record.id}><div><strong>{record.title}</strong><p>{record.notes}</p>
        {record.source_url && <External url={record.source_url}>参照リンク</External>}
        {record.deliverable_id && record.file_name && <a className="link" href={`/api/v1/deliverables/${record.deliverable_id}/download`}>{record.file_name}</a>}</div>
        <div className="actions"><Badge>ID {record.id}</Badge>
          {canWrite && !record.deliverable_id && <button className="button danger small" disabled={pending} aria-label={record.title+"を削除"} onClick={()=>{
            if (window.confirm(`評価証拠「${record.title}」を削除しますか？`)) {
              void run(()=>api(`/evidence/${record.id}`,{method:"DELETE"}),"評価証拠を削除しました。");
            }
          }}>削除</button>}</div></div>) : <Empty title="評価証拠がありません"/>}
    </Panel></div>
    {reviewId && <Panel title="添付文書の確認" detail={files.data?.find(file=>file.id===reviewId)?.title} action={<button className="button secondary small" onClick={()=>setReviewId(null)}>閉じる</button>}>
      {review.isPending && <p className="note">文字を抽出しています。</p>}
      {review.data && (review.data.document.status==="EXTRACTED" ? <div className="stack">
        <p className="note">文書内で見つかったチェック項目名（参考） · {review.data.matches.map(item=>item.name).join("、")||"該当なし"}</p>
        {review.data.document.truncated && <p className="note">文書の先頭部分を表示しています。</p>}
        <pre className="note" style={{whiteSpace:"pre-wrap",overflow:"auto",maxHeight:320}}>{review.data.document.text}</pre>
      </div>:<Empty title={reviewStatus[review.data.document.status]??"文字を抽出できませんでした"}/>)}
    </Panel>}
    {canWrite && <div className="two-columns"><Panel title="提出物を登録・更新"><Form submit={values => run(async () => {
        values.set("teamId",String(team.id));
        if (values.get("submittedAt")) values.set("submittedAt",String(values.get("submittedAt"))+":00+09:00");
        else values.delete("submittedAt");
        const file=values.get("file");
        if (file instanceof File && file.size===0) values.delete("file");
        await api("/deliverables",{ method:"POST",body:values });
      })}>
        <Field label="提出物区分"><select name="category">{Object.entries(deliverableTypes).map(([id,label]) => <option key={id} value={id}>{label}</option>)}</select></Field>
        <Field label="資料名"><input name="title" required maxLength={200}/></Field>
        <Field label="参照URL"><input name="sourceUrl" type="url" maxLength={2000} placeholder="https://"/></Field>
        <Field label="提出日時（JST）"><input name="submittedAt" type="datetime-local"/></Field>
        <Field label="添付ファイル（10 MBまで）"><input name="file" type="file" accept=".pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.md,.txt,.png,.jpg,.jpeg,.webp"/></Field>
        <div className="actions"><button className="button primary" disabled={pending}><Upload size={16}/>登録・更新</button></div>
      </Form></Panel><Panel title="評価証拠を登録"><Form submit={values=>run(()=>write("/evidence",{teamId:team.id,title:values.get("title"),sourceUrl:values.get("url"),notes:values.get("notes")}))}>
        <Field label="評価証拠名"><input name="title" required maxLength={200}/></Field><Field label="参照URL"><input name="url" type="url" maxLength={2000} placeholder="https://"/></Field>
        <div className="full"><Field label="確認内容"><textarea name="notes" required maxLength={10000}/></Field></div>
        <div className="actions full"><button className="button primary" disabled={pending}><Save size={16}/>評価証拠を登録</button></div>
      </Form></Panel></div>}
    {yeas.data?.version && <Panel title="YAY標準評価基準" detail={`${yeas.data.version}${yeas.data.published?"":"（暫定版）"}`}>
      <p className="note">提出物の判定条件は下の各項目から展開できます。採点する項目の判定条件は評価入力に表示されます。</p>
    </Panel>}
    <Panel title="提出物チェックリスト" detail={checks.data ? `${checks.data.filter(item=>item.status==="VERIFIED").length} / ${checks.data.length} 項目確認済み` : undefined}
      action={canWrite && <button className="button primary" disabled={pending || !Object.keys(edits).length}
        onClick={()=>void run(async()=>{
          const rows=Object.entries(edits).map(([code,value])=>({code,...value}));
          await write("/deliverable-checks/batch",{teamId:team.id,rubricId:school.rubric_id,checks:rows},"PUT");
          clearChecks(rows.map(row=>row.code));
        },"提出物のチェックを一括保存しました。")}><Save size={15}/>一括保存{Object.keys(edits).length>0 && `（${Object.keys(edits).length}件）`}</button>}>
      <div className="tabs">{Object.entries(deliverableTypes).map(([key,value]) => <button aria-pressed={key===category} key={key} onClick={()=>setCategory(key)}>{value}</button>)}</div>
      {!checks.data ? <Empty title="チェック項目を表示できません"/> : <div className="table-wrap"><table><thead><tr><th>チェック項目</th><th>提出期限（JST）</th><th>確認状態</th></tr></thead><tbody>
      {checks.data.filter(check=>check.category===category).map(check=><tr key={check.code}><td><strong>{check.name}</strong><small>{check.description}</small>
        {yeas.data?.criteria[check.code] && <YeasCriterionDetails criterion={yeas.data.criteria[check.code]}/>}</td>
        <td>{check.due_label}{check.overdue && <small><Badge tone="amber">期限超過</Badge></small>}</td><td>{canWrite ? <Form
          submit={()=>run(async()=>{
            const value=edits[check.code]??check;
            await write(`/deliverable-checks/${check.code}`,{teamId:team.id,rubricId:school.rubric_id,status:value.status,note:value.note},"PUT");
            clearChecks([check.code]);
          })}>
          <select aria-label={check.name+"の確認状態"} value={edits[check.code]?.status??check.status} disabled={pending}
            onChange={event=>editCheck(check,{status:event.target.value})}>{Object.entries(checkStatus).map(([key,value])=><option key={key} value={key}>{value}</option>)}</select>
          <input aria-label={check.name+"のメモ"} placeholder="確認メモ" value={edits[check.code]?.note??check.note} disabled={pending}
            onChange={event=>editCheck(check,{note:event.target.value})} maxLength={4000}/><div><button className="button secondary small" disabled={pending}>保存</button></div>
        </Form> : <><Badge>{checkStatus[check.status]}</Badge><small>{check.note}</small></>}</td></tr>)}
      </tbody></table></div>}
    </Panel>
  </>;
}

const jobStatus:Record<string,string>={PENDING:"待機中",RUNNING:"処理中",SUCCEEDED:"完了",FAILED:"失敗"};
export function Analysis({ team,canWrite,run,pending }: Controls & { team:Team }) {
  const repos=useData<Repository[]>(query("/repositories",{teamId:team.id}));
  const [selected,setSelected]=useState(0);
  const [tab,setTab]=useState("history");
  const [from,setFrom]=useState("");
  const [to,setTo]=useState("");
  const repo=repos.data?.find(row=>row.id===selected)??repos.data?.[0];
  const history=useData<Job[]>(repo?query("/github/sync-status",{repositoryId:repo.id}):null,3000);
  const githubId=history.data?.find(job=>job.kind==="GITHUB"&&job.status==="SUCCEEDED")?.id;
  const sourceId=history.data?.find(job=>job.kind==="SOURCE"&&job.status==="SUCCEEDED")?.id;
  const github=useData<Job>(githubId?`/analysis/jobs/${githubId}`:null);
  const source=useData<Job>(sourceId?`/analysis/jobs/${sourceId}`:null);
  return <><ErrorNote error={repos.error ?? history.error ?? github.error ?? source.error}/>
    {canWrite && <Panel title="GitHubリポジトリを登録"><Form submit={values=>run(()=>write("/repositories",{
      teamId:team.id,owner:values.get("owner"),repository:values.get("repository"),ref:values.get("ref"),
    }))}>
      <Field label="オーナー"><input name="owner" required maxLength={39}/></Field>
      <Field label="リポジトリ名"><input name="repository" required maxLength={100}/></Field>
      <Field label="対象ブランチ・タグ・コミット"><input name="ref" defaultValue={team.final_ref??"main"} required maxLength={100}/></Field>
      <div className="actions"><button className="button primary" disabled={pending}><GitBranch size={16}/>登録</button></div>
    </Form></Panel>}
    <Panel title="リポジトリ分析" detail={team.baseline_ref?`提供時点の比較元 · ${team.baseline_ref}`:"比較元未設定。差分は空のツリーを比較元にします。"}>{repo ? <div className="form-grid">
      <Field label="リポジトリ"><select value={repo.id} onChange={event=>setSelected(Number(event.target.value))}>{repos.data?.map(row=><option value={row.id} key={row.id}>{row.owner}/{row.repo} · {row.ref}</option>)}</select></Field>
      {canWrite && <div className="actions"><button className="button secondary" disabled={pending}
        onClick={()=>void run(()=>write(`/repositories/${repo.id}/connection-test`,{}),"GitHubに接続できました。")}><Link2 size={16}/>接続確認</button>
      <button className="button primary" disabled={pending}
        onClick={()=>void run(()=>write(`/repositories/${repo.id}/sync`,{from:from||null,to:to||null}),"GitHub同期を予約しました。")}><RefreshCw size={16}/>履歴を同期</button>
      <button className="button secondary" disabled={pending}
        onClick={()=>void run(()=>write(`/repositories/${repo.id}/sync`,{full:true}),"全期間の再取得を予約しました。")}>全期間を再取得</button>
      <button className="button secondary" disabled={pending}
        onClick={()=>void run(()=>write("/analysis/jobs",{repositoryId:repo.id}),"コード分析を予約しました。")}><CodeXml size={16}/>コードを分析</button>
      <button className="button danger" disabled={pending} onClick={()=>{
        if (window.confirm(`DASでの「${repo.owner}/${repo.repo}」の登録を解除しますか？`)) {
          void run(async()=>{
            await api(`/repositories/${repo.id}`,{method:"DELETE"});
            setSelected(0);
          },"リポジトリ登録を解除しました。");
        }
      }}>登録を解除</button></div>}
      {canWrite && <><Field label="同期開始日（JST）"><input type="date" value={from} max={to||undefined} onChange={event=>setFrom(event.target.value)}/></Field>
        <Field label="同期終了日（JST）"><input type="date" value={to} min={from||undefined} onChange={event=>setTo(event.target.value)}/></Field></>}</div> :
      <Empty title="リポジトリが登録されていません"/>}</Panel>
    {repo && <div className="tabs">{[["history","実行履歴"],["activity","GitHub活動"],["source","ソース・言語・技術"]].map(([key,label])=><button key={key} aria-pressed={key===tab} onClick={()=>setTab(key)}>{label}</button>)}</div>}
    {repo && tab==="history" && <Panel title="実行履歴">{history.data?.length ? <div className="table-wrap"><table><thead><tr><th>ジョブ</th><th>種別</th><th>状態</th><th>完了日時</th><th>詳細</th></tr></thead>
      <tbody>{history.data.map(job=><tr key={job.id}><td>#{job.id}</td><td>{job.kind==="GITHUB"?"GitHub同期":"コード分析"}</td><td><Badge tone={job.status==="SUCCEEDED"?"success":job.status==="FAILED"?"amber":"neutral"}>{jobStatus[job.status]}</Badge></td><td>{job.completed_at?date(job.completed_at):"—"}</td><td>{job.error??"—"}</td></tr>)}</tbody>
    </table></div>:<Empty title="実行履歴がありません"/>}</Panel>}
    {repo && tab==="activity" && <ActivityView data={github.data?.result as ActivityResult|undefined} repoId={repo.id} canWrite={canWrite} run={run} pending={pending}/>}
    {repo && tab==="activity" && canWrite && <PullReviewLookup key={repo.id} repoId={repo.id}/>}
    {repo && tab==="source" && <SourceView data={source.data?.result as SourceResult|undefined}/>}
  </>;
}

function PullReviewLookup({repoId}:{repoId:number}) {
  const [number,setNumber]=useState<number|null>(null);
  const detail=useData<{reviews:{author:string;state:string;url:string;summary:string;submittedAt:string}[];partial:boolean}>(
    number ? `/repositories/${repoId}/pull-requests/${number}/reviews` : null);
  return <Panel title="Pull Requestのレビューを確認">
    <Form submit={values=>{const input=Number(values.get("number"));if(input===number) void detail.refetch();else setNumber(input);}}>
      <Field label="Pull Request番号"><input type="number" name="number" min={1} max={2147483647} required/></Field>
      <button className="button secondary">レビューを取得</button>
    </Form>
    <ErrorNote error={detail.error}/>
    {number && detail.isPending && <p className="note">レビューを取得しています。</p>}
    {detail.data && (detail.data.reviews.length ? detail.data.reviews.map((review,index)=><div className="list-item" key={index}>
      <div><External url={review.url}>{review.author} · {date(review.submittedAt)}</External>{review.summary && <p>{review.summary}</p>}</div>
      <Badge>{review.state}</Badge>
    </div>):<Empty title="レビューの記録がありません"/>)}
  </Panel>;
}

const issueCategories:Record<string,string>={MANAGEMENT:"プロジェクト管理",REQUIREMENTS:"要件定義",BASIC_DESIGN:"基本設計",
  DETAILED_DESIGN:"詳細設計",FEATURE:"機能開発",DATABASE:"データベース",TEST:"テスト",BUG:"不具合",TECHNICAL:"技術的課題",
  QUALITY:"品質改善",DOCUMENTATION:"ドキュメント",PRESENTATION:"発表準備",UNCLASSIFIED:"未分類"};
const issueMetricLabels:Record<string,string>={total:"作成",closed:"完了",open:"未完了",completeness:"管理項目充足率",
  assigned:"担当者設定",withDueDate:"期限設定",onTime:"期限内に完了",withCriteria:"完了条件あり",withReports:"コメントあり",
  linkedPullRequests:"PRとの関連",closedBugs:"不具合の完了",overdue:"期限超過",stale:"14日超更新なし",createdInLastWeek:"最終7日間の作成"};

function ActivityView({data,repoId,canWrite,run,pending}:Controls & {data?:ActivityResult;repoId:number}) {
  const classified=useData<{issue_number:number;category:string}[]>(data?query("/github/issue-classifications",{repositoryId:repoId}):null);
  if(!data) return <Panel><Empty title="同期済みデータがありません"/></Panel>;
  return <><Panel title="GitHub活動" detail={<>{data.period?.from || data.period?.to ? `${data.period.from??"開始日指定なし"} ～ ${data.period.to??"終了日指定なし"}（JST）`:data.syncMode==="INCREMENTAL"?"差分同期後の全期間集計":"取得範囲内の活動"}{data.partial && " · 一部取得"}</>}>
    <div className="metric-grid">{[["Issue",data.issues.length],["Commit",data.commits.length],["Pull Request",data.pullRequests.length],["Review",data.reviews.length]].map(([name,count])=><div className="metric" key={name}><div><p>{name}</p><strong>{count}</strong></div></div>)}</div></Panel>
    {data.workflows && <Panel title="GitHub Actionsの実行結果" detail={{COMPLETE:"取得済み",PARTIAL:"一部取得",RATE_LIMITED:"APIの取得上限に到達",UNAVAILABLE:"取得できませんでした"}[data.workflows.status]}>
      {data.workflows.rows.length ? <div className="table-wrap"><table><thead><tr><th>ワークフロー</th><th>対象</th><th>実行日時</th><th>結果</th></tr></thead>
        <tbody>{data.workflows.rows.map(row=><tr key={row.id}><td><External url={row.url}>{row.name}</External></td><td>{row.ref} · {row.sha.slice(0,7)}</td>
          <td>{date(row.createdAt)}</td><td>{row.conclusion||row.status}</td></tr>)}</tbody></table></div>
        : data.workflows.status==="COMPLETE" && <Empty title="取得範囲内に実行記録がありません"/>}
    </Panel>}
    <ErrorNote error={classified.error}/>
    {data.issueMetrics && <Panel title="Issue管理指標" detail={`取得範囲内。期限遵守率は期限と完了日を確認できるIssueを分母とします。基準日 ${data.metricsAsOf??"—"}`}>
      <div className="table-wrap"><table><thead><tr><th>指標</th><th>値</th></tr></thead><tbody>
      {Object.entries(data.issueMetrics).map(([metric,value])=><tr key={metric}><td>{issueMetricLabels[metric]??metric}</td>
        <td>{typeof value==="number"?value:value.denominator?`${value.numerator} / ${value.denominator}（${Math.round(value.numerator/value.denominator*100)}%）`:"対象なし"}</td></tr>)}
      </tbody></table></div></Panel>}
    <Panel title="Issue管理" detail={`本文・設定から確認した管理項目。Projectsは${data.projectsFieldStatus??"未取得"}。`}>
      <div className="table-wrap"><table><thead><tr><th>Issue</th><th>状態</th><th>確認できた項目</th><th>分類</th></tr></thead><tbody>{data.issues.map(row=><tr key={row.number}>
        <td><External url={row.url}>#{row.number} {row.title}</External></td><td>{row.state}</td><td>{Object.entries(row.managementChecks??row.issueBodyChecks).filter(([,present])=>present).map(([key])=>key).join("、")||"—"}
          {row.dueDate && <p className="note">期限 {row.dueDate}</p>}
          {row.milestone && <p className="note">{row.milestone}{row.milestoneDueAt && ` · ${date(row.milestoneDueAt)}`}</p>}
          {row.projectFields?.map((field,index)=><p key={index} className="note"><External url={field.url}>{field.project}</External> · {field.field} {field.value}</p>)}</td>
        <td>{canWrite?<Form key={row.number+":"+classified.data?.find(item=>item.issue_number===row.number)?.category} submit={values=>run(()=>
          write(`/github/issues/${row.number}/classification`,{repositoryId:repoId,category:values.get("category")},"PUT"))}>
          <select name="category" aria-label={`Issue #${row.number} の分類`} defaultValue={classified.data?.find(item=>item.issue_number===row.number)?.category??row.classification??"UNCLASSIFIED"}>
            {Object.entries(issueCategories).map(([key,label])=><option value={key} key={key}>{label}</option>)}</select>
          <button className="button small secondary" disabled={pending}>保存</button>
        </Form>:issueCategories[classified.data?.find(item=>item.issue_number===row.number)?.category??row.classification??"UNCLASSIFIED"]}</td>
      </tr>)}</tbody></table></div></Panel>
    {!!data.issueComments?.length && <Panel title="Issueコメント">{data.issueComments.map((row,index)=><div className="list-item" key={index}><div>
      <External url={row.url}>#{row.issue} · {row.author} · {date(row.createdAt)}</External><p>{row.summary}</p></div></div>)}</Panel>}
    {!!data.branches?.length && <Panel title="ブランチ"><div className="table-wrap"><table><thead><tr><th>名前</th><th>最新コミット</th><th>保護</th></tr></thead>
      <tbody>{data.branches.map(branch=><tr key={branch.name}><td>{branch.name}</td><td>{branch.sha.slice(0,12)}</td><td>{branch.protected?"あり":"—"}</td></tr>)}</tbody></table></div></Panel>}
    {!!data.studentChanges?.length && <Panel title="学生に帰属できた変更" detail="変更量は詳細を取得できたコミットの合計です。">
      <div className="table-wrap"><table><thead><tr><th>学生ID</th><th>コミット（詳細取得 / 全体）</th><th>追加行</th><th>削除行</th><th>変更ファイル延べ数</th></tr></thead>
        <tbody>{data.studentChanges.map(row=><tr key={row.studentId}><td>{row.studentId}</td><td>{row.sampledCommits} / {row.commits}</td>
          <td>{row.added}</td><td>{row.deleted}</td><td>{row.files}</td></tr>)}</tbody></table></div></Panel>}
    <div className="two-columns"><Panel title="Commit履歴">{data.commits.map(row=><div key={row.sha} className="list-item"><div><External url={row.url}>{row.title||row.sha.slice(0,8)}</External><p>{row.author||"作者不明"} · {row.studentId ? `学生ID ${row.studentId}`:"未帰属"}{row.kind==="MERGE"?" · マージ":row.kind==="BOT"?" · Bot":""}</p>
      {row.change && <p className="note">追加 {row.change.added} · 削除 {row.change.deleted} · {row.change.files} ファイル</p>}</div></div>)}</Panel>
    <Panel title="Pull Request・Review">{data.pullRequests.map(row=><div key={row.number} className="list-item"><div><External url={row.url}>#{row.number} {row.title}</External><p>{row.author}</p></div></div>)}
      {data.reviews.map((row,index)=><div className="list-item" key={index}><External url={row.url}>#{row.pullRequest} {row.author}</External><Badge>{row.state}</Badge></div>)}</Panel></div></>;
}

function SourceView({data}:{data?:SourceResult}) {
  const [metric,setMetric]=useState<"codeLines"|"added"|"deleted"|"files">("codeLines");
  const metricNames={codeLines:"コード行数",added:"追加行数",deleted:"削除行数",files:"ファイル数"};
  if(!data) return <Panel><Empty title="コード分析の結果がありません"/></Panel>;
  const languages=Object.entries(data.languages);
  return <><div className="two-columns"><Panel title="言語別使用量" action={<select aria-label="言語グラフの集計単位" value={metric} onChange={event=>setMetric(event.target.value as typeof metric)}>
    {Object.entries(metricNames).map(([key,name])=><option key={key} value={key}>{name}</option>)}</select>} detail={data.partial?`一部取得 · 上限等による省略 ${data.skipped} ファイル`:`除外 ${data.excluded} ファイル`}>
    {languages.length ? <Chart label={`言語別${metricNames[metric]}`} option={{color:[chartBlue,"#38a1db","#7e64d8","#496886","#b87917"],
      tooltip:{trigger:"item"},legend:{bottom:0},series:[{type:"pie",radius:["42%","67%"],center:["50%","44%"],
      data:languages.map(([name,value])=>({name,value:value[metric]}))}]}}/>:<Empty title="集計対象のコードがありません"/>}
    </Panel><Panel title="検出された技術" detail="依存関係ファイル内の記述を集計">
      {Object.keys(data.technologies).length>0 && <Chart label="技術別の宣言ファイル数" option={{color:[chartBlue],tooltip:{},
        grid:{left:112,right:24,top:15,bottom:32},xAxis:{type:"value",minInterval:1},
        yAxis:{type:"category",data:Object.keys(data.technologies)},
        series:[{type:"bar",data:Object.values(data.technologies).map(files=>files.length),barMaxWidth:20}]}}/>}
      {Object.keys(data.technologies).length ? Object.entries(data.technologies).map(([name,files])=><div key={name} className="list-item"><div><strong>{name}</strong><p>{files.join("、")}</p></div><Badge>宣言</Badge></div>) :
      <Empty title="技術の宣言を検出できませんでした"/>}</Panel></div>
    <Panel title="言語別の分析結果"><div className="table-wrap"><table><thead><tr><th>言語</th><th>ファイル</th><th>コード行数</th><th>差分の追加行</th><th>差分の削除行</th><th>テストファイル</th><th>Javaメソッド</th><th>SQLマイグレーション</th></tr></thead>
      <tbody>{languages.map(([name,row])=><tr key={name}><td>{name}</td><td>{num(row.files)}</td><td>{num(row.codeLines)}</td><td>{num(row.added)}</td><td>{num(row.deleted)}</td><td>{num(row.testFiles)}</td><td>{num(row.javaMethods)}</td><td>{num(row.sqlMigrations)}</td></tr>)}</tbody></table></div></Panel>
    {data.technologyUse && <Panel title="技術別の実装・参照根拠"><div className="table-wrap"><table><thead><tr><th>技術</th><th>状態</th><th>ファイル</th></tr></thead><tbody>
      {Object.entries(data.technologyUse).flatMap(([name,signals])=>signals.map(signal=><tr key={name+signal.state+signal.path}>
        <td>{name}</td><td><Badge>{technologyNames[technologyLevel[signal.state]]}</Badge></td><td>{signal.path}</td></tr>))}</tbody></table></div></Panel>}
    <div className="two-columns">
      <Panel title="Javaの責務分離" detail="JavaParserで検出したアノテーションと型。">
        {Object.entries(data.architecture??{}).length ? Object.entries(data.architecture??{}).map(([layer,files])=>
          <div className="list-item" key={layer}><div><strong>{layer}</strong><p>{files.join("、")}</p></div></div>):<Empty title="構造を確認できるJavaファイルがありません"/>}
      </Panel>
      <Panel title="静的解析の確認候補" detail="レビューの手掛かりとして使用します。">
        {data.javaQuality && <div className="stack">
          <p className="note">Java {data.javaQuality.selectedFiles} ファイルを解析対象に選択{data.javaQuality.skippedFiles>0 && ` · 上限により対象外 ${data.javaQuality.skippedFiles} ファイル`}</p>
          {Object.entries(data.javaQuality.engines).map(([engine,status])=><p className="note" key={engine}>
            {engine} · {status.unavailable?"取得できませんでした":status.errors>0?`処理できなかった入力 ${status.errors} 件`:"処理済み"}{status.truncated && " · 指摘の一部を表示"}</p>)}
        </div>}
        {data.javaQuality?.findings.map((finding,index)=><div className="list-item" key={index}><div><strong>{finding.path}:{finding.line}</strong>
          <p>{finding.message}</p></div><Badge>{finding.engine} · {finding.rule}</Badge></div>)}
        {data.quality?.length?data.quality.map((finding,index)=><div className="list-item" key={index}><div><strong>{finding.path}:{finding.line}</strong>
          <p>{finding.message}</p></div><Badge>{finding.rule}</Badge></div>):!data.javaQuality?.findings.length && <Empty title="表示できる指摘はありません"/>}
      </Panel>
    </div>
    {!!data.testResults?.length && <Panel title="記録されたテスト結果" detail="リポジトリに含まれるJUnit XML・JaCoCo。">
      {data.testResults.map(result=><div className="list-item" key={result.path}><div><strong>{result.path}</strong>
        {result.type==="JUNIT_XML" && <p>成功 {result.passed} / {result.tests} · 失敗 {result.failures} · エラー {result.errors} · 保留 {result.skipped}</p>}
        {result.counters?.LINE && <p>行カバレッジ {result.counters.LINE.covered} / {result.counters.LINE.covered+result.counters.LINE.missed}</p>}
        {result.type==="UNREADABLE" && <p>結果ファイルを読み取れません。</p>}</div></div>)}
    </Panel>}
    {!!data.schema?.length && <Panel title="SQLで確認したスキーマ定義">
      <div className="table-wrap"><table><thead><tr><th>ファイル</th><th>テーブル</th><th>主キー</th><th>参照・外部キー記述</th><th>UNIQUE</th><th>NOT NULL</th></tr></thead>
        <tbody>{data.schema.map(row=><tr key={row.path}><td>{row.path}</td>{["tableDefinitions","primaryKeys","foreignKeys","uniqueConstraints","notNullConstraints"].map(metric=><td key={metric}>{row.ddl[metric]}</td>)}</tr>)}</tbody>
      </table></div></Panel>}
    <div className="two-columns"><Inventory title="データベース関連ファイル" files={data.databaseFiles}/><Inventory title="テスト関連ファイル" files={data.testFiles}/></div>
    <Panel title="ファイル別差分" detail={data.baseline?`比較元 ${data.baseline}`:"比較元未設定"}>
      <div className="table-wrap"><table><thead><tr><th>ファイル</th><th>言語</th><th>変更</th><th>追加</th><th>削除</th></tr></thead>
      <tbody>{data.changes.map(change=><tr key={change.path}><td>{change.path}</td><td>{change.language}</td><td>{change.kind}</td><td>{change.added}</td><td>{change.deleted}</td></tr>)}</tbody></table></div></Panel></>;
}


function Inventory({title,files}:{title:string;files?:SourceInventory[]}) {
  return <Panel title={title}>{files?.length ? <div className="table-wrap"><table><thead><tr><th>ファイル</th><th>行数</th><th>型</th><th>メソッド</th></tr></thead>
    <tbody>{files.map(file=><tr key={file.path}><td>{file.path}{file.parseErrors>0 && <small>構文解析できませんでした</small>}</td>
     <td>{file.codeLines}</td><td>{file.javaTypes}</td><td>{file.javaMethods}</td></tr>)}</tbody></table></div>
    :<Empty title={files?"該当するファイルがありません":"分析を再実行すると表示できます"}/>}</Panel>;
}

const technologyLevel={DECLARED:1,REFERENCED:2,IMPLEMENTED:3};
const technologyNames:Record<number,string>={0:"未検出",1:"依存関係登録",2:"コード参照・設定",3:"実装確認"};
type TeamSnapshot={teamId:number;team:string;repository:string;jobId:number;completedAt:string;partial:boolean;
  technologies:Record<string,string[]>;technologyUse?:Record<string,TechnologyEvidence[]>;languages:SourceResult["languages"]};

export function AnalysisComparison({school}:{school:SchoolClass}) {
  const summaries=useData<TeamSnapshot[]>(query("/analysis/comparison",{classId:school.id}));
  const [measure,setMeasure]=useState<"codeLines"|"added"|"deleted"|"files">("codeLines");
  const quantities={codeLines:"コード行数",added:"追加行数",deleted:"削除行数",files:"ファイル数"};
  const teams=new Map<number,{name:string;signals:Map<string,number>;languages:Map<string,number>;partial:boolean}>();
  for(const snapshot of summaries.data??[]){
    const team=teams.get(snapshot.teamId)??{name:snapshot.team,signals:new Map(),languages:new Map(),partial:false};
    for(const name of Object.keys(snapshot.technologies??{})) team.signals.set(name,Math.max(team.signals.get(name)??0,1));
    for(const [name,signals] of Object.entries(snapshot.technologyUse??{})) {
      team.signals.set(name,Math.max(team.signals.get(name)??0,...signals.map(signal=>technologyLevel[signal.state])));
    }
    for(const [name,language] of Object.entries(snapshot.languages??{})) team.languages.set(name,(team.languages.get(name)??0)+language[measure]);
    team.partial ||= snapshot.partial;
    teams.set(snapshot.teamId,team);
  }
  const rows=[...teams.values()];
  const technologies=[...new Set(rows.flatMap(team=>[...team.signals.keys()]))].sort();
  const languages=[...new Set(rows.flatMap(team=>[...team.languages.keys()]))].sort();
  return <><ErrorNote error={summaries.error}/><div className="two-columns">
    <Panel title="チーム別の技術使用状況" detail="成功した最新の解析結果。未検出・依存登録・参照・実装を区別します。">
    {technologies.length ? <Chart label="チーム別技術ヒートマップ" option={{
      tooltip:{formatter:entry=>{const row=Array.isArray(entry)?entry[0]:entry; const value=row.value as number[]; return technologyNames[value[2]];}},
      grid:{left:88,right:18,top:12,bottom:86},
      xAxis:{type:"category",data:technologies,axisLabel:{rotate:35}},
      yAxis:{type:"category",data:rows.map(team=>team.name+(team.partial?"*":"")),inverse:true},
      visualMap:{type:"piecewise",orient:"horizontal",bottom:0,left:"center",pieces:[
        {value:0,label:"未検出",color:"#edf2fa"},{value:1,label:"依存登録",color:"#b6d9ff"},
        {value:2,label:"参照・設定",color:"#529fff"},{value:3,label:"実装確認",color:"#0645b5"},
      ]},
      series:[{type:"heatmap",data:rows.flatMap((team,y)=>technologies.map((name,x)=>[x,y,team.signals.get(name)??0]))}],
    }}/>:<Empty title="比較できる技術分析がありません"/>}
    {rows.some(team=>team.partial) && <p className="note">* 一部取得のチームを含みます。</p>}
    </Panel>
    <Panel title="言語別使用量の比較" detail="同じ計測単位でチームを比較します。" action={<select aria-label="比較の単位" value={measure} onChange={event=>setMeasure(event.target.value as typeof measure)}>
      {Object.entries(quantities).map(([key,label])=><option value={key} key={key}>{label}</option>)}</select>}>
      {languages.length ? <Chart label="チーム別言語使用量" option={{
        tooltip:{trigger:"axis"},legend:{bottom:0},grid:{left:55,right:20,top:16,bottom:56},
        xAxis:{type:"category",data:rows.map(team=>team.name)},yAxis:{type:"value",name:quantities[measure]},
        series:languages.map(name=>({name,type:"bar",stack:"team",data:rows.map(team=>team.languages.get(name)??0)})),
      }}/>:<Empty title="比較できる言語分析がありません"/>}
    </Panel>
  </div></>;
}
