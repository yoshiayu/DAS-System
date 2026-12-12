"use client";
import { sectionFor,type Section } from "./sections";
import { useEffect, useState } from "react";
import { useForm } from "react-hook-form";
import { Button } from "./components/ui/button";
import { QueryClient, QueryClientProvider, useQueryClient } from "@tanstack/react-query";
import { Activity, ArrowDownToLine, ArrowRight, BookOpen, ChartNoAxesCombined, CheckCheck, ChevronsUpDown, ClipboardList,
  FileCheck2, GitBranch, GraduationCap, LayoutDashboard, LogOut, Menu, ShieldCheck, SlidersHorizontal, Users, Workflow } from "lucide-react";
import { api, ApiError, query, type Person, type SchoolClass, type Team, type MemberOption, type Role, type Assessment, num } from "./api";
import { Badge, Chart, chartBlue, Empty, ErrorNote, Field, Panel, Radar, useData } from "./ui";
import { Students, Teams, Rubrics } from "./directory";
import { Settings } from "./settings";
import { Evaluation, Comparison } from "./evaluation";
import { Documents, Analysis, AnalysisComparison } from "./operations";

const navigation = [
  { label: "概要", rows: [{ id: "dashboard", name: "ダッシュボード", icon: LayoutDashboard }] },
  { label: "開発管理", rows: [{ id: "students", name: "学生管理", icon: GraduationCap },{ id: "teams", name: "チーム・役職", icon: Users },
    { id: "documents", name: "提出物・評価根拠", icon: FileCheck2 },{ id: "analysis", name: "GitHub・技術分析", icon: GitBranch }] },
  { label: "評価", rows: [{ id: "evaluation", name: "評価入力", icon: ClipboardList },{ id: "comparison", name: "総合評価・比較", icon: ChartNoAxesCombined },
    { id: "reports", name: "レポート出力", icon: ArrowDownToLine },{ id: "rubrics", name: "評価基準", icon: BookOpen }] },
  { label: "管理", rows: [{ id: "settings", name: "設定・監査ログ", icon: SlidersHorizontal }] },
];

const pageDescriptions: Record<string,string> = {
  dashboard: "チームの開発状況と最終評価の進捗を確認できます。",
  students: "学籍情報の登録、編集、一括取り込みを行います。",
  teams: "開発形式に合わせてメンバーと担当役職を設定します。",
  documents: "提出物を確認し、最終評価に使用する根拠を記録します。",
  analysis: "GitHubの開発履歴、ソース差分、使用言語と技術を確認します。",
  evaluation: "評価根拠を参照し、項目ごとに講師の判断を記録します。",
  comparison: "確定済みの評価をチームや学生ごとに比較します。",
  reports: "確定済みの評価をPDF、Excel、CSVで出力します。",
  rubrics: "2026年度後期実施要項の評価項目、配点と出典を確認します。",
  settings: "クラス、アカウント、最終審査の開始と操作履歴を管理します。",
};

export function Brand() {
  return <div className="brand"><span><Workflow size={22}/></span><div>DAS<small>Development Assessment</small></div></div>;
}

function Login({ done }: { done: () => void }) {
  const [error,setError] = useState<Error|null>(null);
  const {register,handleSubmit,formState:{isSubmitting}}=useForm<{username:string;password:string}>();
  const submit=handleSubmit(async fields=>{
    setError(null);
    try {
      await api("/auth/login",{method:"POST",body:new URLSearchParams(fields)});
      done();
    } catch (failure) { setError(failure as Error); }
  });
  return <main className="login"><section className="login-intro"><Brand/><div className="login-copy"><span className="eyebrow">開発審査ワークスペース</span>
    <h1>チーム開発総合評価・<br/>技術分析システム</h1><p>提出物、開発履歴、評価根拠を確認し、最終審査の結果を記録します。</p></div>
    <div className="login-motif" aria-hidden="true"><div/><div/><div/><div/></div></section>
    <section className="login-main"><div className="login-box"><ShieldCheck size={32}/><h2>ログイン</h2><p>発行されたユーザー名とパスワードでログインしてください。</p>
      <ErrorNote error={error}/><form onSubmit={submit}><Field label="ユーザー名"><input {...register("username",{required:true})} required autoComplete="username"/></Field>
      <Field label="パスワード"><input {...register("password",{required:true})} type="password" required autoComplete="current-password"/></Field>
      <Button type="submit" disabled={isSubmitting}>{isSubmitting ? "認証中…" : "ログイン"}<ArrowRight size={18}/></Button></form>
    </div></section></main>;
}

function Dashboard({ school, teams, navigate }: { school: SchoolClass | null; teams: Team[]; navigate: (page: string) => void }) {
  const overview = useData<Record<string,number>>(school ? query("/dashboard",{ classId: school.id }) : null);
  const comparison = useData<Assessment[]>(school?.phase === "FINAL" ? query("/charts/comparison",{ classId: school.id, sessionId: school.session_id }) : null);
  if (!school) return <Panel><Empty title="クラスが登録されていません">設定でクラスを登録すると、開発状況を表示できます。</Empty></Panel>;
  const scores = comparison.data?.filter(row => row.finalized && row.result.summary) ?? [];
  const people = scores.flatMap(row => row.result.individuals);
  const stats = [
    { label: "登録学生", value: overview.data?.students, icon: GraduationCap, color: "sky", detail: "クラス内の有効な学生" },
    { label: "開発チーム", value: overview.data?.teams, icon: Users, color: "blue", detail: "個人開発を含むチーム数" },
    { label: "評価確定", value: overview.data?.finalized, icon: CheckCheck, color: "amber", detail: "確定済みのチーム数" },
    { label: "提出物", value: overview.data?.deliverables, icon: FileCheck2, color: "purple", detail: "登録済みの成果物" },
  ];
  return <><section className="overview-banner"><div><Badge tone={school.phase === "FINAL" ? "success" : "amber"}>{school.phase === "FINAL" ? "最終審査" : "開発期間"}</Badge>
    <h2>{school.name}の開発状況</h2><p>{school.academic_year}年度 {school.semester} · {school.phase === "FINAL" ? "評価入力と確定が可能です。" : "提出物と評価根拠を収集できます。"}</p></div>
    <button className="button secondary" onClick={() => navigate(school.phase === "FINAL" ? "evaluation" : "documents")}>{school.phase === "FINAL" ? "評価入力へ" : "提出物を確認"}<ArrowRight size={16}/></button></section>
    <ErrorNote error={overview.error ?? comparison.error}/>
    <div className="metric-grid">{stats.map(stat => <div className="metric" key={stat.label}><div><p>{stat.label}</p><strong>{num(stat.value)}</strong></div><span className={stat.color}><stat.icon size={19}/></span><small>{stat.detail}</small></div>)}</div>
    <div className="two-columns"><Panel title="チーム比較" detail="確定済み評価の1人あたり平均点">
      {scores.length ? <Chart label="チーム平均点" option={{
        grid: { left: 98,right: 24,top: 16,bottom: 36 }, xAxis: { type: "value",max: 100 }, yAxis: { type: "category",data: scores.map(row => row.teamName) },
        tooltip: {}, series: [{ type: "bar",data: scores.map(row => row.result.summary?.average),itemStyle: { color: chartBlue,borderRadius: [0,5,5,0] } }],
      }}/> : <Empty title="確定済みの評価がありません">最終評価を確定すると、チームごとの平均点が表示されます。</Empty>}</Panel>
    <Panel title="クラス総合" detail="確定済みの学生の区分別平均">
      {people.length ? <Radar label="クラス総合" labels={["チーム全体","役職別","個人開発"]} maxima={[40,40,20]}
        values={(["teamPoints","rolePoints","individualPoints"] as const).map(key => people.reduce((total,person) => total + (person[key] ?? 0),0)/people.length)} />
        : <Empty title="集計データがありません"/>}</Panel></div>
    <div className="two-columns">
      <Panel title="評価分布" detail="確定済みの学生数"><div className="metric-grid">
        {["S","A","B","C","D"].map(rank => <div key={rank} className="list-item"><Badge tone="success">{rank}</Badge><strong>{people.length ? people.filter(person=>person.rank===rank).length : "—"}</strong></div>)}
      </div></Panel>
      <Panel title="データ収集"><div className="stack">
        <div className="list-item"><span>GitHubリポジトリ</span><strong>{num(overview.data?.repositories)}</strong></div>
        <div className="list-item"><span>評価根拠</span><strong>{num(overview.data?.evidence)}</strong></div>
        <div className="list-item"><span>失敗した分析ジョブ</span><strong>{num(overview.data?.failed_jobs)}</strong></div>
      </div></Panel>
    </div>
    <Panel title="チーム一覧" action={<button className="button secondary" onClick={() => navigate("teams")}>チーム管理<ArrowRight size={15}/></button>}>
      {!teams.length ? <Empty title="チームが登録されていません"/> : <div className="table-wrap"><table><thead><tr><th>チーム</th><th>アプリケーション</th><th>開発形式</th><th>評価状態</th></tr></thead><tbody>
      {teams.map(team => <tr key={team.id}><td><strong>{team.name}</strong></td><td>{team.project_name}</td><td>{team.format === 1 ? "個人開発" : `${team.format}名チーム`}</td>
      <td><Badge tone={team.finalized_at ? "success" : "neutral"}>{team.finalized_at ? "確定済み" : "未確定"}</Badge></td></tr>)}</tbody></table></div>}
    </Panel></>;
}

function Workspace({ user,initialPage }: { user: Person;initialPage:Section }) {
  const client = useQueryClient();
  const [page,setPage] = useState<Section>(initialPage);
  const [mobile,setMobile] = useState(false);
  const [classId,setClassId] = useState(0);
  const [teamId,setTeamId] = useState(0);
  const [studentId,setStudentId] = useState(0);
  const [role,setRole] = useState("");
  const [error,setError] = useState<Error|null>(null);
  const [notice,setNotice] = useState("");
  const [pending,setPending] = useState(false);
  const classes = useData<SchoolClass[]>("/classes");
  const school = classes.data?.find(row => row.id === classId) ?? classes.data?.[0] ?? null;
  const teams = useData<Team[]>(school ? `/classes/${school.id}/teams` : null);
  const team = teams.data?.find(row => row.id === teamId) ?? null;
  const members = useData<MemberOption[]>(team ? `/teams/${team.id}/members` : null);
  const member = members.data?.find(row => row.id === studentId) ?? null;
  const roles = useData<Role[]>("/roles");
  const personRoles = useData<Role[]>(team && member ? `/teams/${team.id}/members/${member.id}/roles` : null);
  const admin = user.roles.includes("ADMIN");
  const canWrite = admin || user.roles.includes("INSTRUCTOR");
  const selectedRole = page==="evaluation" && !member ? "" : role;
  const activeNav = navigation.flatMap(group => group.rows).find(row => row.id === page)!;
  const pageUsesTeam = ["documents","analysis","evaluation","reports","comparison"].includes(page);

  useEffect(() => {
    if (!notice) return;
    const timer = window.setTimeout(() => setNotice(""),4000);
    return () => window.clearTimeout(timer);
  },[notice]);

  useEffect(()=>{
    const changePage=()=>{setPage(sectionFor(window.location.pathname));setMobile(false);};
    window.addEventListener("popstate",changePage);
    return ()=>window.removeEventListener("popstate",changePage);
  },[]);

  async function run(action: () => Promise<unknown>, message = "保存しました。") {
    setError(null);
    setPending(true);
    try { await action(); await client.invalidateQueries(); setNotice(message); }
    catch (failure) {
      if (failure instanceof ApiError && failure.status===401) await client.invalidateQueries({queryKey:["/auth/me"]});
      setError(failure as Error);
    }
    finally { setPending(false); }
  }

  function navigate(next: string) {
    setError(null);
    setMobile(false);
    const section=sectionFor(next);
    if (section!==page) window.history.pushState(null,"",section==="dashboard"?"/":"/"+section);
    setPage(section);
  }

  function chooseTeam(next: number) {
    setTeamId(next);
    setStudentId(0);
    setRole("");
  }

  return <div className="workspace"><aside className={"sidebar"+(mobile?" open":"")}><Brand/>
    <nav aria-label="メインメニュー">{navigation.map(group => <div key={group.label} className="nav-group"><p>{group.label}</p>{group.rows.map(row =>
      <button key={row.id} className={row.id === page ? "active" : ""} aria-current={row.id === page ? "page" : undefined} onClick={() => navigate(row.id)}><row.icon size={18}/>{row.name}</button>)}</div>)}</nav>
    <div className="profile"><span>{user.username.slice(0,2).toUpperCase()}</span><div><strong>{user.username}</strong><small>{admin ? "管理者" : canWrite ? "講師" : "閲覧者"}</small></div>
      <button title="ログアウト" aria-label="ログアウト" onClick={() => void run(async () => { await api("/auth/logout",{ method: "POST" }); window.location.reload(); })}><LogOut size={17}/></button></div>
    </aside>
    <div className="workspace-main"><header className="topbar"><div className="breadcrumb"><button className="mobile-menu" aria-label="メニュー" onClick={() => setMobile(!mobile)}><Menu size={20}/></button>
      <Activity size={17}/> <span>DAS</span><span className="slash">/</span><strong>{activeNav.name}</strong></div>
      <label className="class-select"><span>クラス</span><select aria-label="クラス" value={school?.id ?? ""} onChange={event => { setClassId(Number(event.target.value)); chooseTeam(0); }}>
        {!classes.data?.length && <option value="">選択できるクラスがありません</option>}
        {classes.data?.map(row => <option key={row.id} value={row.id}>{row.academic_year}年度 {row.semester} · {row.name}</option>)}
      </select><ChevronsUpDown size={15}/></label></header>
      <main className="content">
      <div className="page-heading"><div><h1>{activeNav.name}</h1><p>{pageDescriptions[page]}</p></div>
        {school && <Badge tone={school.phase === "FINAL" ? "success" : "amber"}>{school.phase === "FINAL" ? "最終審査" : school.phase === "DEVELOPMENT" ? "開発期間" : "評価基準未設定"}</Badge>}</div>
      {pageUsesTeam && <div className="selectors"><Field label="チーム"><select aria-label="チーム" value={team?.id ?? ""} onChange={event => chooseTeam(Number(event.target.value))}>
        <option value="">{page === "reports" || page === "comparison" ? "クラス全体" : "チームを選択"}</option>{teams.data?.map(row => <option key={row.id} value={row.id}>{row.name}</option>)}
      </select></Field>{["evaluation","comparison","reports"].includes(page) && <Field label="メンバー"><select aria-label="メンバー" value={member?.id ?? ""} disabled={!team} onChange={event => { setStudentId(Number(event.target.value));setRole(""); }}>
        <option value="">チーム全体</option>{members.data?.map(row => <option key={row.id} value={row.id}>{row.name}</option>)}</select></Field>}
      {["evaluation","comparison","reports"].includes(page) && <Field label="役職"><select aria-label="役職" value={selectedRole} disabled={page==="evaluation" && !member} onChange={event => setRole(event.target.value)}>
        <option value="">指定なし</option>{(member?personRoles.data:roles.data)?.map(row => <option key={row.code} value={row.code}>{row.code} · {row.name}</option>)}</select></Field>}</div>}
      <ErrorNote error={error ?? classes.error ?? teams.error ?? members.error ?? personRoles.error}/>
      {notice && <div className="toast" role="status">{notice}</div>}
      {page === "dashboard" && <Dashboard school={school} teams={teams.data ?? []} navigate={navigate}/>}
      {page === "settings" && <Settings school={school} admin={admin} canWrite={canWrite} run={run} pending={pending}/>}
      {page === "rubrics" && <Rubrics school={school}/>}
      {page === "students" && school && <Students key={school.id} school={school} classes={classes.data ?? []} canWrite={canWrite} run={run} pending={pending}/>}
      {page === "teams" && school && <Teams key={school.id} school={school} teams={teams.data ?? []} roles={roles.data ?? []} canWrite={canWrite} run={run} pending={pending}/>}
      {page === "documents" && school && team && <Documents key={team.id} team={team} school={school} canWrite={canWrite} run={run} pending={pending}/>}
      {page === "analysis" && school && <AnalysisComparison school={school}/>}
      {page === "analysis" && team && <Analysis key={team.id} team={team} canWrite={canWrite} run={run} pending={pending}/>}
      {page === "evaluation" && school?.session_id && team && <Evaluation key={team.id} team={team} school={school} member={member} role={selectedRole} canWrite={canWrite} run={run} pending={pending}/>}
      {["comparison","reports"].includes(page) && school?.session_id && <Comparison key={page} school={school} team={team} member={member} role={role} reportOnly={page === "reports"}/>}
      {((["students","teams","comparison","reports"].includes(page) && !school) ||
        (["documents","analysis","evaluation"].includes(page) && !team) ||
        (["evaluation","comparison","reports"].includes(page) && school && !school.session_id)) &&
        <Panel><Empty title={!school ? "クラスを登録してください" : ["documents","analysis","evaluation"].includes(page) && !team ? "チームを選択してください" : "評価基準が割り当てられていません"}/></Panel>}
      </main></div></div>;
}

function Session({initialPage}:{initialPage:Section}) {
  const client=useQueryClient();
  const session = useData<Person>("/auth/me");
  if (session.isPending) return <div className="initial">DAS を読み込み中…</div>;
  if (session.error instanceof ApiError && session.error.status === 401) return <Login done={()=>{
    client.removeQueries({predicate:entry=>entry.queryKey[0]!=="/auth/me"});
    void session.refetch();
  }}/>;
  if (!session.data) return <main className="connection"><Brand/><ErrorNote error={session.error}/><button className="button primary" onClick={() => void session.refetch()}>再接続</button></main>;
  return <Workspace user={session.data} initialPage={initialPage}/>;
}

export function Application({initialPage="dashboard"}:{initialPage?:Section}) {
  const [queryClient] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 20000, refetchOnWindowFocus: false } } }));
  return <QueryClientProvider client={queryClient}><Session initialPage={initialPage}/></QueryClientProvider>;
}
