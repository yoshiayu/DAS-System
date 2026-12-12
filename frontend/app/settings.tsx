"use client";
import { useState } from "react";
import { api, date, query, write, type Audit, type SchoolClass } from "./api";
import { Badge, Empty, ErrorNote, Field, Form, Panel, useData } from "./ui";
import type { Runner } from "./directory";

type AccountRole = "ADMIN" | "INSTRUCTOR" | "VIEWER";
type Account = { id:string; username:string; role:AccountRole; self:boolean; classIds:number[] };
type ManagedClass = Pick<SchoolClass,"id"|"academic_year"|"semester"|"name"> & {archived_at:string|null};
type Controls = { run:Runner; pending:boolean };
const roleLabels: Record<AccountRole,string> = { INSTRUCTOR:"講師",VIEWER:"閲覧者",ADMIN:"管理者" };
const classLabel = (row:ManagedClass) => `${row.academic_year}年度 ${row.semester} · ${row.name}`;
const field = (data:FormData,key:string) => String(data.get(key) ?? "").trim();

export function Settings({school,admin,canWrite,run,pending}:Controls & {school:SchoolClass|null;admin:boolean;canWrite:boolean}) {
  const classes=useData<ManagedClass[]>(admin?"/admin/classes":null);
  return <>
    {canWrite && <FinalPhase key={school?.id} school={school} run={run} pending={pending}/>}
    {admin && <>
      <ErrorNote error={classes.error}/>
      <ClassManagement classes={classes.data??[]} run={run} pending={pending}/>
      <AccountManagement classes={classes.data?.filter(row=>!row.archived_at)??[]} run={run} pending={pending}/>
    </>}
    {canWrite && <AuditLogs school={school} classes={classes.data??[]} admin={admin} run={run} pending={pending}/>}
  </>;
}

function FinalPhase({school,run,pending}:Controls & {school:SchoolClass|null}) {
  const [open,setOpen]=useState(false);
  return <Panel title="最終審査の開始" detail="最終提出物、完成アプリ、発表、開発履歴が確認できる段階で開始します。">
    {school?.phase==="FINAL" ? <Badge tone="success">最終審査中</Badge> : school?.session_id ? <div className="stack">
      <label className="actions"><input type="checkbox" checked={open} onChange={event=>setOpen(event.target.checked)}/> {school.name}の最終審査を開始する</label>
      <div><button className="button primary" disabled={pending || !open} onClick={()=>void run(async()=>{
        await write(`/evaluation-sessions/${school.session_id}/phase`,{},"PUT");
        setOpen(false);
      },"最終審査を開始しました。")}>最終審査を開始</button></div>
    </div> : <Empty title="評価セッションがありません"/>}
  </Panel>;
}

function ClassManagement({classes,run,pending}:Controls & {classes:ManagedClass[]}) {
  const [edit,setEdit]=useState<ManagedClass|null>(null);
  const [reset,setReset]=useState(0);
  return <Panel title="クラス管理">
    {classes.length>0 && <div className="table-wrap"><table><thead><tr><th>クラス</th><th>状態</th><th>操作</th></tr></thead>
      <tbody>{classes.map(row=><tr key={row.id}><td>{classLabel(row)}</td>
        <td><Badge tone={row.archived_at?"neutral":"success"}>{row.archived_at?"削除済み":"有効"}</Badge></td>
        <td><div className="actions"><button className="button secondary small" disabled={pending}
          aria-label={row.name+"を編集"} onClick={()=>setEdit(row)}>編集</button>
          <button className={row.archived_at?"button secondary small":"button danger small"} disabled={pending}
            aria-label={row.name+(row.archived_at?"を復元":"を削除")} onClick={()=>{
              if (!row.archived_at && !window.confirm(`「${row.name}」を削除しますか？ 学生や評価は保存され、クラス管理から復元できます。`)) return;
              void run(async()=>{
                await api(row.archived_at?`/classes/${row.id}/restore`:`/classes/${row.id}`,{method:row.archived_at?"PUT":"DELETE"});
                if (edit?.id===row.id) setEdit(null);
              },row.archived_at?"クラスを復元しました。":"クラスを削除しました。");
            }}>{row.archived_at?"復元":"削除"}</button></div></td></tr>)}</tbody></table></div>}
    <Form key={edit?.id??`new-${reset}`} className="form-grid management-form" submit={values=>run(async()=>{
      await write(edit?`/classes/${edit.id}`:"/classes",{
        academicYear:Number(values.get("year")),semester:field(values,"semester"),name:field(values,"name"),
      },edit?"PUT":"POST");
      setEdit(null);
      setReset(value=>value+1);
    },edit?"クラスを更新しました。":"クラスを登録しました。")}>
      <Field label="年度"><input name="year" type="number" min={2000} max={2100} defaultValue={edit?.academic_year??2026} required/></Field>
      <Field label="学期"><select name="semester" defaultValue={edit?.semester??"後期"}>
        {edit && !["前期","後期"].includes(edit.semester) && <option>{edit.semester}</option>}
        <option>前期</option><option>後期</option>
      </select></Field>
      <Field label="クラス名"><input name="name" required maxLength={100} defaultValue={edit?.name}/></Field>
      <div className="actions"><button className="button primary" disabled={pending}>{edit?"クラスの変更を保存":"クラスを登録"}</button>
        {edit && <button type="button" className="button secondary" onClick={()=>setEdit(null)}>キャンセル</button>}</div>
    </Form>
  </Panel>;
}

function AccountManagement({classes,run,pending}:Controls & {classes:ManagedClass[]}) {
  const accounts=useData<Account[]>("/accounts");
  const [edit,setEdit]=useState<Account|null>(null);
  const [reset,setReset]=useState(0);
  const classNames=new Map(classes.map(row=>[row.id,row.name]));
  return <Panel title="アカウント管理" detail="講師には担当クラスを選択し、発行したユーザー名とパスワードでログインしてもらいます。">
    <ErrorNote error={accounts.error}/>
    {accounts.data && <div className="table-wrap"><table><thead><tr><th>ユーザー名</th><th>権限</th><th>担当クラス</th><th>操作</th></tr></thead>
      <tbody>{accounts.data.map(row=><tr key={row.id}><td>{row.username}{row.self && <small>ログイン中</small>}</td><td>{roleLabels[row.role]}</td>
        <td>{row.role==="ADMIN"?"すべて":row.classIds.map(id=>classNames.get(id)).filter(Boolean).join("、")||"未割り当て"}</td>
        <td><div className="actions">
          <button className="button secondary small" disabled={pending} aria-label={row.username+"を編集"} onClick={()=>setEdit(row)}>編集</button>
          {!row.self && <button className="button danger small" disabled={pending} aria-label={row.username+"を削除"} onClick={()=>{
            if (!window.confirm(`「${row.username}」を削除しますか？ このアカウントはログインできなくなります。`)) return;
            void run(async()=>{
              await api(`/accounts/${encodeURIComponent(row.id)}`,{method:"DELETE"});
              if (edit?.id===row.id) setEdit(null);
            },"アカウントを削除しました。");
          }}>削除</button>}
        </div></td></tr>)}</tbody></table></div>}
    <Form key={edit?.id??`new-${reset}`} className="form-grid management-form" submit={values=>run(async()=>{
      const role=edit?.self?"ADMIN":field(values,"role");
      const classIds=values.getAll("classes").map(Number);
      if (role==="INSTRUCTOR" && !classIds.length) throw new Error("講師の担当クラスを1つ以上選択してください。");
      await write(edit?`/accounts/${encodeURIComponent(edit.id)}`:"/accounts",{
        username:field(values,"username"),password:String(values.get("password")),role,classIds,
      },edit?"PUT":"POST");
      setEdit(null);
      setReset(value=>value+1);
    },edit?"アカウントを更新しました。":"アカウントを発行しました。")}>
      <Field label="ユーザー名"><input name="username" minLength={2} maxLength={100} required defaultValue={edit?.username} autoComplete="off"/></Field>
      <Field label={edit?"新しいパスワード（変更時のみ）":"初期パスワード"}><input name="password" type="password" minLength={12} maxLength={72} required={!edit} autoComplete="new-password"/></Field>
      <Field label="システム権限"><select name="role" defaultValue={edit?.role??"INSTRUCTOR"} disabled={edit?.self}>
        {Object.entries(roleLabels).map(([value,label])=><option key={value} value={value}>{label}</option>)}
      </select></Field>
      <fieldset className="full account-class-picker"><legend>担当クラス</legend>
        {classes.map(row=><label key={row.id} className="actions">
          <input type="checkbox" name="classes" value={row.id} defaultChecked={edit?.classIds.includes(row.id)}/> {classLabel(row)}
        </label>)}
        {!classes.length && <p className="note">選択できるクラスがありません。</p>}
      </fieldset>
      <div className="actions full"><button className="button primary" disabled={pending}>{edit?"アカウントの変更を保存":"発行"}</button>
        {edit && <button type="button" className="button secondary" onClick={()=>setEdit(null)}>キャンセル</button>}</div>
    </Form>
  </Panel>;
}

function AuditLogs({school,classes,admin,run,pending}:Controls & {school:SchoolClass|null;classes:ManagedClass[];admin:boolean}) {
  const [scope,setScope]=useState("current");
  const classId=admin && scope!=="current" ? Number(scope)||null : school?.id??null;
  return <Panel title="監査ログ" action={admin && <Field label="監査ログの表示範囲">
    <select value={scope} onChange={event=>setScope(event.target.value)}>
      <option value="current">{school?`表示中のクラス · ${school.name}`:"表示中のクラスなし"}</option>
      <option value="system">システムの操作</option>
      {classes.map(row=><option key={row.id} value={row.id}>{classLabel(row)}{row.archived_at?"（削除済み）":""}</option>)}
    </select></Field>}>
    <AuditTable key={classId??"system"} classId={classId} admin={admin} run={run} pending={pending}/>
  </Panel>;
}

function AuditTable({classId,admin,run,pending}:Controls & {classId:number|null;admin:boolean}) {
  const [cursors,setCursors]=useState<number[]>([]);
  const audit=useData<Audit[]>(admin || classId!=null ? query("/audit-logs",{classId,before:cursors.at(-1)}) : null);
  const entries=audit.data??[];
  return <>
    <ErrorNote error={audit.error}/>
    {entries.length ? <div className="table-wrap"><table><thead><tr><th>日時（JST）</th><th>操作ユーザー</th><th>操作</th><th>対象</th>{admin && <th>管理</th>}</tr></thead>
      <tbody>{entries.map(entry=><tr key={entry.id}><td>{date(entry.created_at)}</td><td>{entry.username}</td><td>{entry.action}</td><td>{entry.subject}</td>
        {admin && <td>{entry.deletable ? <button className="button danger small" disabled={pending} aria-label={`監査ログ ${entry.id} を削除`}
          onClick={()=>{
            if (window.confirm(`監査ログ「${entry.action} · ${entry.subject}」を削除しますか？ 削除の操作は別の行に記録されます。`)) {
              void run(()=>api(`/audit-logs/${entry.id}`,{method:"DELETE"}),"監査ログを削除しました。");
            }
        }}>削除</button> : <span className="note">保持対象</span>}</td>}</tr>)}</tbody></table></div> : <Empty title="操作履歴がありません"/>}
    {(cursors.length>0 || entries.length===250) && <div className="actions management-form">
      <button className="button secondary small" disabled={!cursors.length || pending} onClick={()=>setCursors(values=>values.slice(0,-1))}>新しい履歴へ</button>
      <button className="button secondary small" disabled={entries.length<250 || pending} onClick={()=>setCursors(values=>[...values,entries[entries.length-1].id])}>古い履歴へ</button>
    </div>}
  </>;
}
