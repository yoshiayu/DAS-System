"use client";
import { useMemo, useState } from "react";
import { Pencil, Plus } from "lucide-react";
import { z } from "zod";
import { getCoreRowModel, getFilteredRowModel, getPaginationRowModel, flexRender, useReactTable, createColumnHelper } from "@tanstack/react-table";
import { categories, date, query, write, type Audit, type Individual, type Item, type MemberOption, type Role, type SchoolClass, type Student, type Team } from "./api";
import { Badge, Empty, ErrorNote, External, Field, Form, Panel, Radar, ResultTable, useData } from "./ui";

import { RosterImport } from "./roster-import";

export type Runner = (action: () => Promise<unknown>, message?: string) => Promise<void>;
type Controls = { canWrite: boolean; run: Runner; pending: boolean };
const field = (data: FormData,key: string) => String(data.get(key) ?? "").trim();
const studentSchema = z.object({
  studentNumber: z.string().trim().min(1).max(40),
  name: z.string().trim().min(1).max(120),
  githubLogin: z.string().max(39).regex(/^[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$/).nullable(),
});

export function Students({ school, classes, canWrite, run, pending }: Controls & { school: SchoolClass; classes:SchoolClass[] }) {
  const students = useData<Student[]>(query("/students",{ classId: school.id }));
  const [edit,setEdit] = useState<Student|null>(null);
  const [selectedStudent,setSelectedStudent]=useState<number|null>(null);
  const profile=useData<{student:Student;team:{name:string;project_name:string}|null;result:Individual|null;finalized:boolean;
    evidence:{id:number;title:string;source_url:string|null}[];activity:{commits:number;sampledCommits:number;added:number;deleted:number}[]}>(
      selectedStudent?`/students/${selectedStudent}/profile`:null);
  const [search,setSearch] = useState("");
  const [targetClass,setTargetClass]=useState("");
  const columns = useMemo(() => {
    const col = createColumnHelper<Student>();
    return [col.accessor("studentNumber",{ header: "学籍番号" }),col.accessor("name",{ header: "氏名",cell:info=><button className="link" onClick={()=>setSelectedStudent(info.row.original.id)}>{info.getValue()}</button> }),
      col.accessor("githubLogin",{ header: "GitHub",cell: info => info.getValue() || "—" }),
      col.accessor("active",{ header: "状態",cell: info => <Badge tone={info.getValue()?"success":"neutral"}>{info.getValue()?"有効":"無効"}</Badge> }),
      col.display({ id: "actions",header: "操作",cell: info => canWrite && <button className="button secondary small" onClick={() => {setEdit(info.row.original);setTargetClass("");}}><Pencil size={13}/>編集</button> })];
  },[canWrite]);
  const data = useMemo(() => students.data ?? [],[students.data]);
  const table = useReactTable({ data,columns,state: { globalFilter: search },getCoreRowModel: getCoreRowModel(),
    getFilteredRowModel: getFilteredRowModel(),getPaginationRowModel: getPaginationRowModel(),initialState:{pagination:{pageIndex:0,pageSize:10}} });

  return <><ErrorNote error={students.error ?? profile.error}/><Panel title="学生一覧" className="student-list" action={<div className="student-list-controls">
    <input aria-label="学生を検索" placeholder="氏名・学籍番号で検索" value={search} onChange={event => {setSearch(event.target.value);table.setPageIndex(0);}}/>
    <Field label="表示件数"><select value={table.getState().pagination.pageSize} onChange={event=>{
      table.setPageSize(Number(event.target.value));
      table.setPageIndex(0);
    }}>{[10,25,50,100].map(size=><option value={size} key={size}>{size}件</option>)}</select></Field>
  </div>}>
    {!table.getRowModel().rows.length ? <Empty title="該当する学生がいません"/> : <div className="table-wrap"><table><thead>
      {table.getHeaderGroups().map(group => <tr key={group.id}>{group.headers.map(header => <th key={header.id}>{flexRender(header.column.columnDef.header,header.getContext())}</th>)}</tr>)}
    </thead><tbody>{table.getRowModel().rows.map(row => <tr key={row.id}>{row.getVisibleCells().map(cell => <td key={cell.id}>{flexRender(cell.column.columnDef.cell,cell.getContext())}</td>)}</tr>)}</tbody></table>
    {table.getPageCount()>1 && <div className="actions"><button className="button secondary small" disabled={!table.getCanPreviousPage()} onClick={() => table.previousPage()}>前へ</button>
      <span>{table.getState().pagination.pageIndex+1} / {table.getPageCount()}</span><button className="button secondary small" disabled={!table.getCanNextPage()} onClick={() => table.nextPage()}>次へ</button></div>}</div>}
  </Panel>
  {selectedStudent && <Panel title={profile.data?.student.name??"学生詳細"} detail={profile.data
    ? [profile.data.student.studentNumber,profile.data.team?.name,profile.data.team?.project_name].filter(Boolean).join(" · "):undefined}
    action={<button className="button secondary small" onClick={()=>setSelectedStudent(null)}>閉じる</button>}>
    {profile.isPending && <p className="note">学生情報を読み込んでいます。</p>}
    {profile.data && <div className="stack">
      {profile.data.student.responsibility && <p>担当機能 · {profile.data.student.responsibility}</p>}
      {profile.data.result? <><Badge tone={profile.data.finalized?"success":"neutral"}>{profile.data.finalized?"確定済み":"下書き"}</Badge>
        <ResultTable people={[profile.data.result]}/><Radar label="学生の総合評価" labels={["チーム全体","役職別","個人開発"]}
          values={[profile.data.result.teamPoints,profile.data.result.rolePoints,profile.data.result.individualPoints]} maxima={[40,40,20]}/></>
        :<p className="note">所属チームの評価情報はありません。</p>}
      {!!profile.data.evidence.length && <div><strong>評価根拠</strong>{profile.data.evidence.map(item=><p key={item.id}><External url={item.source_url}>{item.title}</External></p>)}</div>}
      {!!profile.data.activity.length && <div><strong>確認できたGitHubの変更</strong>{profile.data.activity.map((item,index)=><p className="note" key={index}>
        詳細取得 {item.sampledCommits} / {item.commits} コミット · 追加 {item.added} · 削除 {item.deleted}</p>)}</div>}
    </div>}
  </Panel>}
  {canWrite && <div className="two-columns"><Panel title={edit?"学生を編集":"学生を登録"} action={edit && <button className="button secondary small" onClick={() => setEdit(null)}>新規登録へ</button>}>
    <Form key={edit?.id ?? 0} submit={values => run(async () => {
      const clearOptional=values.get("clearOptional")==="on";
      const retain=<T,>(value:T|null,previous:T|null|undefined)=>value??(clearOptional?null:previous??null);
      const input=studentSchema.safeParse({ studentNumber: field(values,"number"), name: field(values,"name"),githubLogin: field(values,"github")||null });
      if (!input.success) throw new Error("学籍番号、氏名、GitHubアカウントを確認してください。");
      await write(edit?`/students/${edit.id}`:"/students",{ classId: school.id,...input.data,
        githubLogin:retain(input.data.githubLogin,edit?.githubLogin),yearLevel:retain(Number(values.get("yearLevel"))||null,edit?.yearLevel),
        githubUserId:retain(Number(values.get("githubUserId"))||null,edit?.githubUserId),commitEmail:retain(field(values,"commitEmail")||null,edit?.commitEmail),
        responsibility:retain(field(values,"responsibility")||null,edit?.responsibility),notes:retain(field(values,"notes")||null,edit?.notes) },edit?"PUT":"POST");
      if (edit) setEdit(null);
    })}>
      <Field label="学籍番号"><input name="number" required maxLength={40} defaultValue={edit?.studentNumber}/></Field>
      <Field label="氏名"><input name="name" required maxLength={120} defaultValue={edit?.name}/></Field>
      <Field label="GitHubユーザー名"><input name="github" maxLength={39} defaultValue={edit?.githubLogin ?? ""}/></Field>
      <details className="full"><summary>学年・担当機能・追加のGit情報</summary><div className="form-grid">
        <Field label="学年"><input name="yearLevel" type="number" min={1} max={8} defaultValue={edit?.yearLevel??""}/></Field>
        <Field label="GitHubユーザーID"><input name="githubUserId" type="number" min={1} defaultValue={edit?.githubUserId??""}/></Field>
        <Field label="Commitメールアドレス"><input name="commitEmail" type="email" maxLength={254} defaultValue={edit?.commitEmail??""}/></Field>
        <Field label="担当機能"><input name="responsibility" maxLength={500} defaultValue={edit?.responsibility??""}/></Field>
        <Field label="備考"><textarea name="notes" maxLength={2000} defaultValue={edit?.notes??""}/></Field></div>
      </details>
      {edit && <label className="actions full"><input name="clearOptional" type="checkbox"/>空欄にした任意項目を削除する</label>}
      <div className="actions"><button className="button primary" disabled={pending}><Plus size={16}/>{edit?"変更を保存":"登録"}</button></div>
    </Form>
      {edit && <>
        <p className="note">学籍番号の訂正と、任意項目の明示的な削除は個別編集で行います。</p>
        {classes.length>1 && <div className="stack student-transfer">
          <Field label="移動先のクラス"><select value={targetClass} onChange={event=>setTargetClass(event.target.value)}>
            <option value="">クラスを選択</option>{classes.filter(item=>item.id!==school.id).map(item=>
              <option value={item.id} key={item.id}>{item.academic_year}年度 {item.semester} {item.name}</option>)}
          </select></Field>
          <p className="note">チーム・評価の登録前にクラスを変更できます。</p>
          <button type="button" className="button secondary" disabled={!targetClass || pending} onClick={()=>void run(async()=>{
            await write(`/students/${edit.id}/class`,{classId:Number(targetClass)},"PUT");
            setEdit(null);setSelectedStudent(null);setTargetClass("");
          },"学生の所属クラスを変更しました。")}>クラスを変更</button>
        </div>}
      </>}
    </Panel>
    <RosterImport classId={school.id} run={run} pending={pending}/>
  </div>}</>;

}

export function Teams({ school, teams, roles, canWrite, run, pending }: Controls & { school: SchoolClass; teams: Team[]; roles: Role[] }) {
  const [edit,setEdit] = useState<Team|null>(null);
  const [reverse,setReverse] = useState("");
  const people = useData<Student[]>(query("/students",{ classId: school.id }));
  const members = useData<MemberOption[]>(edit ? `/teams/${edit.id}/members` : null);
  const matches = useData<{id:number;team_id:number;name:string;team_name:string}[]>(reverse ? query(`/roles/${reverse}/members`,{ classId:school.id }) : null);
  return <><ErrorNote error={people.error ?? members.error ?? matches.error}/>
    <Panel title="チーム一覧">{teams.length ? <div className="table-wrap"><table><thead><tr><th>チーム</th><th>アプリケーション</th><th>人数</th><th>ベースライン</th><th>操作</th></tr></thead>
      <tbody>{teams.map(team => <tr key={team.id}><td>{team.name}</td><td>{team.project_name}</td><td>{team.format}名</td><td>{team.baseline_ref ?? "—"}</td>
      <td>{canWrite && <button className="button secondary small" onClick={() => setEdit(team)}><Pencil size={13}/>編集</button>}</td></tr>)}</tbody></table></div> : <Empty title="チームが登録されていません"/>}</Panel>
    {canWrite && (!edit || members.data) && <Panel title={edit?"チーム・役職の編集":"チームを登録"}
      detail="1〜5名で編成します。同じ学生を複数の役職に選ぶと兼務になります。"
      action={edit && <button className="button secondary small" onClick={() => setEdit(null)}>新規登録へ</button>}>
      <Form key={edit?.id ?? 0} submit={data => run(async () => {
        const assignments = new Map<number,string[]>();
        roles.forEach(role => {
          const id = Number(data.get(role.code));
          assignments.set(id,[...(assignments.get(id) ?? []),role.code]);
        });
        const format = Number(data.get("format"));
        if (assignments.size!==format || assignments.has(0) || roles.length!==5) throw new Error("5役職すべての担当者を選び、担当する学生の人数を開発形式と一致させてください。");
        await write(edit?`/teams/${edit.id}`:"/teams",{ classId:school.id,name:field(data,"name"),projectName:field(data,"project"),
          baselineRef:field(data,"baseline")||null,developmentTheme:field(data,"theme")||null,
          developmentPurpose:field(data,"purpose")||null,startDate:field(data,"startDate")||null,endDate:field(data,"endDate")||null,
          difficulty:field(data,"difficulty")||null,finalRef:field(data,"finalRef")||null,format,members:[...assignments].map(([studentId,roles])=>({ studentId,roles })) },edit?"PUT":"POST");
        setEdit(null);
      })}>
        <Field label="チーム名"><input name="name" required maxLength={120} defaultValue={edit?.name}/></Field>
        <Field label="アプリケーション名"><input name="project" required maxLength={160} defaultValue={edit?.project_name}/></Field>
        <Field label="開発形式"><select name="format" required defaultValue={edit?.format ?? ""}>
          <option value="">人数を選択</option><option value={1}>1名（個人開発）</option>
          {[2,3,4,5].map(size=><option key={size} value={size}>{size}名チーム</option>)}
        </select></Field>
        <Field label="提供時点のコミット・タグ"><input name="baseline" maxLength={100} defaultValue={edit?.baseline_ref ?? ""}/></Field>
        <details className="full"><summary>開発テーマ・期間・難易度</summary><div className="form-grid">
          <Field label="開発テーマ"><input name="theme" maxLength={200} defaultValue={edit?.development_theme??""}/></Field>
          <Field label="開発目的"><textarea name="purpose" maxLength={2000} defaultValue={edit?.development_purpose??""}/></Field>
          <Field label="開始日"><input name="startDate" type="date" defaultValue={edit?.start_date??""}/></Field>
          <Field label="終了日"><input name="endDate" type="date" defaultValue={edit?.end_date??""}/></Field>
          <Field label="開発難易度"><select name="difficulty" defaultValue={edit?.difficulty??""}><option value="">未指定</option>
            <option value="BEGINNER">初級</option><option value="INTERMEDIATE">中級</option><option value="ADVANCED">上級</option></select></Field>
          <Field label="最終提出時点のコミット・タグ"><input name="finalRef" maxLength={100} defaultValue={edit?.final_ref??""}/></Field>
        </div></details>
        {roles.map(role => <Field key={role.code} label={role.code+" · "+role.name}><select name={role.code} required defaultValue={members.data?.find(member => member.roles.split(",").includes(role.code))?.id ?? ""}>
          <option value="">学生を選択</option>{people.data?.filter(student => student.active).map(student => <option key={student.id} value={student.id}>{student.studentNumber} · {student.name}</option>)}</select></Field>)}
        <div className="actions full"><button className="button primary" disabled={pending || !roles.length}><Plus size={16}/>{edit?"変更を保存":"登録"}</button></div>
      </Form></Panel>}
    <Panel title="役職で検索"><div className="stack"><Field label="担当役職"><select value={reverse} onChange={event => setReverse(event.target.value)}><option value="">役職を選択</option>
      {roles.map(role => <option value={role.code} key={role.code}>{role.code} · {role.name}</option>)}</select></Field>
      {matches.data?.map(match => <div className="list-item" key={match.id}><strong>{match.name}</strong><span>{match.team_name}</span></div>)}
      {reverse && matches.data?.length===0 && <Empty title="担当者がいません"/>}</div></Panel></>;
}

export function Settings({ school,classes,admin,canWrite,run,pending }: { school:SchoolClass|null; classes:SchoolClass[]; admin:boolean; canWrite:boolean; run:Runner; pending:boolean }) {
  const audit = useData<Audit[]>(school && canWrite ? query("/audit-logs",{ classId:school.id }) : null);
  const [open,setOpen] = useState(false);
  return <>{admin && <><div className="two-columns"><Panel title="クラスを登録">
    <Form submit={values => run(() => write("/classes",{ academicYear:Number(values.get("year")),semester:field(values,"semester"),name:field(values,"name") }))}>
      <Field label="年度"><input name="year" type="number" min={2000} max={2100} defaultValue={2026} required/></Field>
      <Field label="学期"><select name="semester" defaultValue="後期"><option>前期</option><option>後期</option></select></Field>
      <Field label="クラス名"><input name="name" required maxLength={100}/></Field><button className="button primary" disabled={pending}>クラスを登録</button>
    </Form></Panel><Panel title="最終審査の開始" detail="最終提出物、完成アプリ、発表、開発履歴が確認できる段階で開始します。">
      {school?.phase==="FINAL" ? <Badge tone="success">最終審査中</Badge> : school?.session_id ? <div className="stack">
        <label className="actions"><input type="checkbox" checked={open} onChange={event => setOpen(event.target.checked)}/> {school.name}の最終審査を開始する</label>
        <button className="button primary" disabled={pending || !open} onClick={() => void run(async () => {
          await write(`/evaluation-sessions/${school.session_id}/phase`,{},"PUT");setOpen(false);
        },"最終審査を開始しました。")}>最終審査を開始</button></div> : <Empty title="評価セッションがありません"/>}</Panel></div>
      <Panel title="アカウントを発行"><Form submit={values => run(() => write("/accounts",{ username:field(values,"username"),password:String(values.get("password")),
        role:field(values,"role"),classIds:values.getAll("classes").map(Number) }))}>
        <Field label="ユーザー名"><input name="username" required maxLength={100}/></Field>
        <Field label="初期パスワード"><input name="password" type="password" minLength={12} required autoComplete="new-password"/></Field>
        <Field label="システム権限"><select name="role"><option value="INSTRUCTOR">講師</option><option value="VIEWER">閲覧者</option><option value="ADMIN">管理者</option></select></Field>
        <Field label="担当クラス"><select name="classes" multiple>{classes.map(value => <option key={value.id} value={value.id}>{value.name}</option>)}</select></Field>
        <div className="actions full"><button className="button primary" disabled={pending}>発行</button></div>
      </Form></Panel></>}
    {canWrite && <><ErrorNote error={audit.error}/><Panel title="クラスの監査ログ">{audit.data?.length ? <div className="table-wrap"><table><thead><tr><th>日時（JST）</th><th>操作ユーザー</th><th>操作</th><th>対象</th></tr></thead>
      <tbody>{audit.data.map(entry=><tr key={entry.id}><td>{date(entry.created_at)}</td><td>{entry.username}</td><td>{entry.action}</td><td>{entry.subject}</td></tr>)}</tbody></table></div> : <Empty title="操作履歴がありません"/>}</Panel></>}</>;
}

export function Rubrics({ school }: { school:SchoolClass|null }) {
  const versions = useData<{id:string; source_file:string}[]>("/rubrics");
  const selected = school?.rubric_id ?? versions.data?.[0]?.id;
  const rubric = useData<Item[]>(selected ? `/rubrics/${selected}/items` : null);
  const [category,setCategory] = useState("TEAM");
  const items = rubric.data?.filter(item => item.category===category) ?? [];
  return <><ErrorNote error={versions.error ?? rubric.error}/><Panel title="正式評価基準" detail={versions.data?.find(version => version.id===selected)?.source_file} action={selected && <Badge>{selected}</Badge>}>
    <div className="tabs">{Object.entries(categories).map(([code,name])=><button key={code} aria-pressed={code===category} onClick={()=>setCategory(code)}>{name}</button>)}</div>
    <div className="table-wrap"><table><thead><tr><th>評価項目</th><th>評価内容</th><th>配点</th><th>PDFページ</th></tr></thead>
      <tbody>{items.map(item => <tr key={item.code}><td><strong>{item.name}</strong><small>{item.code}</small></td><td>{item.description}</td><td>{item.points}</td><td>p. {item.sourcePage}</td></tr>)}</tbody>
      <tfoot><tr><th colSpan={2}>合計</th><td>{items.reduce((sum,item)=>sum+item.points,0)}点</td><td/></tr></tfoot></table></div>
  </Panel></>;
}
