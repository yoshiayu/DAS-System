"use client";
import { useRef, useState } from "react";
import { Check, FileDown, LockKeyhole, Save, Upload } from "lucide-react";
import { api, categories, gradeLabels, num, query, write, type Assessment, type Evidence, type MemberOption, type SchoolClass, type Team } from "./api";
import type { Runner } from "./directory";
import { YeasCriterionDetails, type YeasCatalog } from "./standards";
import { AiPanel } from "./ai-panel";
import { Badge, Chart, Empty, ErrorNote, Field, Form, Panel, Radar, ReportLinks, ResultTable, useData } from "./ui";

type DraftMark = { studentKey:number; itemCode:string; grade:string|null; evidenceId:number|null; comment:string; substituteActivity:string|null };
type ImportPreview = { marks:{change:DraftMark;points:number|null;location:string}[]; issues:{location:string;message:string}[]; skipped:number; blank:number };
const editKey = (studentKey:number,itemCode:string) => `${studentKey}:${itemCode}`;

export function Evaluation({ school, team, member, role, canWrite, run, pending }: {
  school:SchoolClass; team:Team; member:MemberOption|null; role:string; canWrite:boolean; run:Runner; pending:boolean;
}) {
  const assessment = useData<Assessment>(query(`/assessments/teams/${team.id}`,{ sessionId:school.session_id }));
  const evidence = useData<Evidence[]>(query("/evidence",{ teamId:team.id }));
  const [reopenReason,setReopenReason]=useState("");
  const [section,setSection]=useState<string|null>(null);
  const activePreviews=useRef(new Map<string,number>());
  const [previews,setPreviews]=useState<Record<string,number|null>>({});
  const [previewError,setPreviewError]=useState<Error|null>(null);
  const [edits,setEdits]=useState<Record<string,DraftMark>>({});
  const [excel,setExcel]=useState<ImportPreview|null>(null);
  const view = assessment.data;
  const yeas=useData<YeasCatalog>(view?.yeasVersion?query("/yeas/catalog",{classId:school.id,version:view.yeasVersion}):null);
  if (!view) return <Panel><ErrorNote error={assessment.error}/><Empty title={assessment.isPending?"評価を読み込み中…":"評価を読み込めませんでした"}/></Panel>;
  if (view.phase!=="FINAL") return <Panel title="開発期間"><Empty title="評価入力は最終審査で有効になります">提出物・評価根拠のページから根拠を登録できます。</Empty></Panel>;
  const allowed = !member ? ["TEAM"] : ["INDIVIDUAL",...(member.roles ? member.roles.split(",") : [])];
  const category = role || (section && allowed.includes(section) ? section : allowed[0]);
  const studentKey = member?.id ?? 0;
  const items = view.items.filter(item => item.category===category);
  const marks = view.marks.filter(mark => mark.studentKey===studentKey);
  const editable = canWrite && !view.finalized;
  const person = view.result.individuals.find(row => row.studentId===member?.id);
  const transition = { sessionId:view.sessionId,teamId:team.id,revision:view.revision };
  const finished = view.result.gradedItems===view.result.requiredItems && view.result.summary!=null;
  const editCount = Object.keys(edits).length;
  const finalPdf = "/api/v1"+query("/reports/download",{
    classId:school.id,sessionId:view.sessionId,teamId:team.id,studentId:member?.id,format:"pdf",
  });

  function formValue(itemCode:string): DraftMark {
    const mark=marks.find(entry=>entry.itemCode===itemCode);
    return edits[editKey(studentKey,itemCode)] ?? { studentKey,itemCode,grade:mark?.grade??null,evidenceId:mark?.evidenceId??null,
      comment:mark?.comment??"",substituteActivity:mark?.substituteActivity??null };
  }

  function update(itemCode:string, fields:Partial<DraftMark>) {
    const value=formValue(itemCode);
    setEdits(previous=>({...previous,[editKey(studentKey,itemCode)]:{...value,...fields}}));
  }

  function rowPoints(itemCode:string) {
    const id = `${view!.revision}:${editKey(studentKey,itemCode)}`;
    return Object.hasOwn(previews,id) ? previews[id] : marks.find(mark => mark.itemCode===itemCode)?.points ?? null;
  }

  async function preview(itemCode:string,grade:string) {
    const id = `${view!.revision}:${editKey(studentKey,itemCode)}`;
    const sequence = (activePreviews.current.get(id) ?? 0)+1;
    activePreviews.current.set(id,sequence);
    setPreviewError(null);
    setPreviews(previous=>({...previous,[id]:null}));
    if (!grade) return;
    try {
      const result=await write<{points:number}>("/assessments/item-preview",{...transition,studentKey,itemCode,grade});
      if (activePreviews.current.get(id)===sequence) setPreviews(previous=>({...previous,[id]:result.points}));
    } catch (failure) {
      if (activePreviews.current.get(id)===sequence) setPreviewError(failure as Error);
    }
  }

  return <><ErrorNote error={evidence.error ?? previewError}/><div className="two-columns"><Panel title={member?.name ?? team.name} detail={team.project_name}
      action={<Badge tone={view.finalized?"green":"amber"}>{view.finalized?"確定済み":"講師確認中"}</Badge>}>
      <div className="stack"><p>評価入力 <strong>{view.result.gradedItems} / {view.result.requiredItems}</strong> 項目</p>
        <progress aria-label="評価入力の進捗" className="w-full accent-teal-700" value={view.result.gradedItems} max={view.result.requiredItems || 1}/>
        <p className="note">チーム合計 {num(view.result.summary?.total)} / {team.format*100} 点　チーム平均 {num(view.result.summary?.average)} / 100 点</p>
        {person && <p>個人総合点 <strong>{num(person.total)} / 100</strong>　{person.rank && <Badge tone="green">{person.rank}</Badge>}</p>}
        {view.finalized && <div className="actions"><a className="button primary" href={finalPdf}><FileDown size={16}/>最終レポートPDF</a></div>}
        {editable && <div className="actions"><button className="button primary" disabled={pending || !finished || editCount>0}
          onClick={() => { if(window.confirm(`${team.name}の評価を確定しますか？`)) void run(() => write("/assessments/finalize",transition),"評価を確定しました。"); }}><LockKeyhole size={16}/>チーム評価を確定</button>
          {editCount>0 ? <span className="note">確定する前に下書きを保存してください。</span> :
            !finished && <span className="note">全項目の入力後に確定できます。</span>}</div>}
        {canWrite && view.finalized && <div className="form-grid"><Field label="評価を再開する理由"><input value={reopenReason} maxLength={4000} onChange={event => setReopenReason(event.target.value)}/></Field>
          <button className="button secondary" disabled={pending||!reopenReason.trim()} onClick={() => void run(async () => {
            await write("/assessments/reopen",{...transition,reason:reopenReason});setReopenReason("");
          },"評価の編集を再開しました。")}>評価を再開</button></div>}</div>
    </Panel><Panel title={person ? "個人総合レーダー" : "チーム総合レーダー"}>
      <Radar label={person?.name ?? team.name} labels={["チーム全体","役職別","個人開発"]} maxima={[40,40,20]} values={person ?
        [person.teamPoints,person.rolePoints,person.individualPoints] :
        (["teamPoints","rolePoints","individualPoints"] as const).map(key => view.result.summary ?
          view.result.individuals.reduce((sum,row) => sum+(row[key] ?? 0),0)/view.result.individuals.length : null)}/>
    </Panel></div>
    {editable && <Panel title="Excelから評価を読み込む"
      detail="このチームのテンプレートに評価を入力して読み込むと、学生・役職ごとの入力欄に反映されます。">
      <div className="stack">
        <div className="actions"><a className="button secondary" href={"/api/v1"+query("/assessments/import/template",{
          sessionId:view.sessionId,teamId:team.id,
        })}><FileDown size={16}/>評価入力用Excelテンプレートをダウンロード</a></div>
        <Form submit={values=>run(async ()=>{
          values.set("sessionId",String(view.sessionId));
          values.set("teamId",String(team.id));
          const next=await api<ImportPreview>("/assessments/import/preview",{method:"POST",body:values});
          const newEdits:Record<string,DraftMark>={};
          const newPoints:Record<string,number|null>={};
          for (const row of next.marks) {
            const key=editKey(row.change.studentKey,row.change.itemCode);
            const previewKey=`${view.revision}:${key}`;
            const existing=view.marks.find(mark=>mark.studentKey===row.change.studentKey && mark.itemCode===row.change.itemCode);
            newEdits[key]={...row.change,comment:row.change.comment || existing?.comment || "",
              evidenceId:row.change.evidenceId ?? existing?.evidenceId ?? null,
              substituteActivity:row.change.substituteActivity ?? existing?.substituteActivity ?? null};
            newPoints[previewKey]=row.points;
            activePreviews.current.set(previewKey,(activePreviews.current.get(previewKey)??0)+1);
          }
          setEdits(previous=>({...previous,...newEdits}));
          setPreviews(previous=>({...previous,...newPoints}));
          setExcel(next);
        },"Excelの読み込みが完了しました。")}>
          <Field label="評価のExcelファイル"><input type="file" name="file" accept=".xlsx" required/></Field>
          <div className="actions"><button className="button secondary" disabled={pending}><Upload size={16}/>読み込んで入力欄に反映</button></div>
        </Form>
        <p className="note">学籍番号、役職、評価証拠IDまたは評価証拠名、判断理由、置き換え活動の列も読み込めます。既存の評価に反映するには下書きを保存してください。</p>
        {excel && <div className="note" role="region" aria-label="Excelの読み込み結果">
          <strong>{excel.marks.length}項目を入力欄に反映しました。</strong>
          {excel.skipped>0 && <p>ほかのチームの行 {excel.skipped} 件を読み飛ばしました。</p>}
          {excel.blank>0 && <p>テンプレートの未記入行 {excel.blank} 件を読み飛ばしました。</p>}
          {excel.issues.length>0 && <details open><summary>確認が必要な行 {excel.issues.length} 件</summary><ul>
            {excel.issues.map(issue=><li key={issue.location}>{issue.location} · {issue.message}</li>)}
          </ul></details>}
        </div>}
      </div>
    </Panel>}
    <Panel title={categories[category]+"の入力"} detail={yeas.data?.version ? `YAY標準評価基準 · ${yeas.data.version}${yeas.data.published?"":"（暫定版）"}` : undefined}>
      <ErrorNote error={yeas.error}/>
      {!role && <div className="tabs">{allowed.map(value => <button key={value} aria-pressed={value===category} onClick={() => {setSection(value);}}>{categories[value]}</button>)}</div>}
      <Form className="stack" submit={()=>run(async ()=>{
        const changes=Object.values(edits).filter(change=>{
          const previous=view.marks.find(mark=>mark.studentKey===change.studentKey && mark.itemCode===change.itemCode);
          return previous ? previous.grade!==change.grade || previous.evidenceId!==change.evidenceId ||
            previous.comment!==change.comment || (previous.substituteActivity??null)!==change.substituteActivity : change.grade!==null;
        });
        if (!changes.length) {
          setEdits({});
          setPreviews({});
          return;
        }
        const incomplete=changes.find(change=>change.grade && !change.comment.trim());
        if (incomplete) {
          const item=view.items.find(entry=>entry.code===incomplete.itemCode);
          const target=view.members.find(entry=>entry.id===incomplete.studentKey);
          throw new Error(`${target?.name ?? team.name}の「${item?.name ?? incomplete.itemCode}」に判断理由を入力してください。`);
        }
        await write("/assessments/draft",{...transition,marks:changes},"PUT");
        setEdits({});
        setPreviews({});
        setExcel(null);
      },"評価の下書きを保存しました。")}>
      <div className="table-wrap"><table><thead><tr><th>評価項目</th><th>配点</th><th>講師評価</th><th>得点</th><th>評価証拠（任意）</th><th>判断理由</th></tr></thead><tbody>
        {items.map(item => {
          const mark=marks.find(value => value.itemCode===item.code);
          const value=formValue(item.code);
          return <tr className="score-row" key={item.code}><td><strong>{item.name}</strong><small>{item.description} · PDF p.{item.sourcePage}</small>{yeas.data?.criteria[item.code] && <YeasCriterionDetails criterion={yeas.data.criteria[item.code]} assessment/>}</td><td>{item.points}</td>
            <td>{editable ? <select aria-label={item.name+"の評価"} value={value.grade ?? ""} onChange={event=>{
              const grade=event.target.value;
              update(item.code,{grade:grade||null});
              void preview(item.code,grade);
            }}><option value="">未評価</option>
              {Object.entries(gradeLabels).map(([value,label]) => <option key={value} value={value}>{label}</option>)}</select> : gradeLabels[mark?.grade ?? ""] || "未評価"}</td>
            <td>{num(rowPoints(item.code))}</td><td>{editable ? <select aria-label={item.name+"の評価証拠"} value={value.evidenceId ?? ""} onChange={event=>update(item.code,{evidenceId:Number(event.target.value)||null})}><option value="">未選択</option>
              {evidence.data?.map(value => <option key={value.id} value={value.id}>{value.title}</option>)}</select> : evidence.data?.find(value => value.id===mark?.evidenceId)?.title ?? "—"}</td>
            <td>{editable ? <div className="stack"><textarea aria-label={item.name+"の判断理由"} maxLength={4000} value={value.comment} onChange={event=>update(item.code,{comment:event.target.value})}/>
              {team.format===1 && member && <input aria-label={item.name+"の置き換え活動"} maxLength={2000} placeholder="置き換え活動（該当時）" value={value.substituteActivity??""}
                onChange={event=>update(item.code,{substituteActivity:event.target.value||null})}/>}</div>
              : <>{mark?.comment || "—"}{mark?.substituteActivity && <small>{mark.substituteActivity}</small>}</>}</td></tr>;
        })}</tbody></table></div>
      {editable && <div className="actions"><button className="button primary" disabled={pending || editCount===0}><Save size={16}/>下書きを保存</button>
        {editCount>0 && <><span className="note">未保存 {editCount} 項目</span><button type="button" className="button secondary" disabled={pending}
          onClick={()=>{activePreviews.current.clear();setEdits({});setPreviews({});setExcel(null);}}>入力を取り消す</button></>}
      </div>}
      </Form>
    </Panel>
    <Panel title={categories[category]+"のレーダー"}><Radar label={categories[category]} labels={items.map(item => item.name)} maxima={items.map(item => item.points)}
      values={items.map(item => rowPoints(item.code))}/></Panel>
    <NarrativePanel sessionId={view.sessionId} teamId={team.id} studentKey={studentKey} editable={editable} run={run} pending={pending}/>
    {canWrite && <AiPanel sessionId={view.sessionId} teamId={team.id} studentKey={studentKey} items={items} evidence={evidence.data??[]}
      editable={editable} run={run} pending={pending}/>}
    <Panel title="個人総合点"><ResultTable people={view.result.individuals}/></Panel>
  </>;
}

function NarrativePanel({sessionId,teamId,studentKey,editable,run,pending}:{
  sessionId:number;teamId:number;studentKey:number;editable:boolean;run:Runner;pending:boolean;
}) {
  const labels={strengths:"強み",improvements:"改善項目",learningPlan:"今後の学習・改善提案",instructorSummary:"講師総評"};
  const notes=useData<Record<keyof typeof labels,string>>(query("/assessments/narrative",{sessionId,teamId,studentKey}));
  if(!editable && !notes.error && (!notes.data || !Object.values(notes.data).some(Boolean))) return null;
  return <Panel title={studentKey?"学生への講師所見":"チームへの講師所見"} detail="記入した所見は確定後のレポートに含まれます。">
    <ErrorNote error={notes.error}/>
    {notes.data && (editable?<Form key={studentKey+JSON.stringify(notes.data)} submit={values=>run(()=>write("/assessments/narrative",{
      sessionId,teamId,studentKey,narrative:Object.fromEntries(Object.keys(labels).map(key=>[key,String(values.get(key)??"")])),
    },"PUT"),"講師所見を保存しました。")}>
      {Object.entries(labels).map(([key,label])=><Field key={key} label={label}><textarea name={key} maxLength={key==="instructorSummary"?4000:2000}
        defaultValue={notes.data?.[key as keyof typeof labels]}/></Field>)}
      <button className="button secondary" disabled={pending}>講師所見を保存</button>
    </Form>:Object.entries(labels).map(([key,label])=>notes.data?.[key as keyof typeof labels] &&
      <div className="list-item" key={key}><div><strong>{label}</strong><p>{notes.data[key as keyof typeof labels]}</p></div></div>))}
  </Panel>;
}

export function Comparison({ school,team,member,role,reportOnly }: { school:SchoolClass; team:Team|null; member:MemberOption|null;role:string;reportOnly:boolean }) {
  const assessments=useData<Assessment[]>(query("/charts/comparison",{ classId:school.id,sessionId:school.session_id }));
  const [search,setSearch]=useState("");
  const [rank,setRank]=useState("");
  const [sort,setSort]=useState("team");
  const [teamFilter,setTeamFilter]=useState<number[]>([]);
  const roleProfiles=useData<{teamId:number;team:string;studentId:number;student:string;role:string;points:number;maximum:number}[]>(
    !reportOnly && role ? query("/charts/roles",{classId:school.id,sessionId:school.session_id}):null);
  const candidates=assessments.data?.filter(view=>view.finalized)??[];
  const selectedTeams=candidates.filter(view=>teamFilter.includes(view.teamId)).map(view=>view.teamId);
  const views=candidates.filter(view=>team ? view.teamId===team.id :
    selectedTeams.length===0 || selectedTeams.includes(view.teamId));
  const profiles=roleProfiles.data?.filter(row=>row.role===role && views.some(view=>view.teamId===row.teamId)
    && (!member || row.studentId===member.id))??[];
  const people=views.flatMap(view=>view.result.individuals.map(person=>({ view,person }))).filter(({person}) =>
    (!member || person.studentId===member.id) && (!role || person.roles.includes(role)) &&
    (!rank || person.rank===rank) && (person.name.includes(search) || person.number.includes(search)));
  if (sort==="score") people.sort((a,b)=>(b.person.total??0)-(a.person.total??0));
  const href=(format:string) => "/api/v1"+query("/reports/download",{ classId:school.id,sessionId:school.session_id,teamId:team?.id,
    teamIds:!team && selectedTeams.length ? selectedTeams.join(",") : null,studentId:member?.id,role:role||null,format });
  const teamPicker=(label:string) => <Field label={label}><select multiple value={selectedTeams.map(String)}
    onChange={event=>setTeamFilter([...event.currentTarget.selectedOptions].map(option=>Number(option.value)))}>
    {candidates.map(candidate=><option value={candidate.teamId} key={candidate.teamId}>{candidate.teamName}</option>)}
  </select></Field>;
  return <><ErrorNote error={assessments.error ?? roleProfiles.error}/>
    {reportOnly ? <Panel title="出力対象" detail={(team?.name ?? school.name) + (member ? " · "+member.name : "")} action={people.length>0 && <ReportLinks href={href}/>}>
      {!team && candidates.length>1 && <>{teamPicker("出力するチーム")}<p className="note">選択を解除するとクラス全体が対象になります。</p></>}
      {people.length ? <p className="note"><Check size={15} className="inline"/> 確定済みの学生 {people.length} 名を出力できます。</p> : <Empty title="確定済みの評価がありません"/>}
      <a className="link mt-3" href="/api/v1/reports/class-bundle">参照できる全クラスのPDFをZIPで出力</a></Panel>
      : <Panel title="確定済みのチーム比較" detail="各チームの総合点を所属学生数で割った平均点を比較します。">
      {!team && candidates.length>1 && teamPicker("比較するチーム")}
      {views.length ? <Chart label="確定済みチーム平均点" option={{ color:["#148777"],grid:{left:45,right:25,top:25,bottom:40},
        tooltip:{},xAxis:{type:"category",data:views.map(view=>view.teamName)},yAxis:{type:"value",max:100},
        series:[{type:"bar",data:views.map(view=>view.result.summary?.average),barMaxWidth:45,itemStyle:{borderRadius:[5,5,0,0]}}] }} /> :
        <Empty title="確定済みの評価がありません"/>}</Panel>}
    {!reportOnly && role && <Panel title={role+"担当者の比較"} detail="選択した役職の確定点を比較します。">
      {profiles.length ? <Chart label={role+"担当者の確定点"} option={{color:["#148777"],grid:{left:52,right:24,top:30,bottom:74},
        tooltip:{trigger:"axis"},xAxis:{type:"category",data:profiles.map(row=>row.student+" / "+row.team),axisLabel:{rotate:24}},
        yAxis:{type:"value",max:Math.max(...profiles.map(row=>row.maximum)),name:"役職点"},
        series:[{type:"bar",data:profiles.map(row=>row.points),barMaxWidth:40}]}}/>:<Empty title="該当する役職評価がありません"/>}
    </Panel>}
    <Panel title="学生別結果">{!reportOnly && <div className="form-grid mb-3"><Field label="氏名・学籍番号"><input value={search} onChange={event=>setSearch(event.target.value)}/></Field>
      <Field label="評価ランク"><select value={rank} onChange={event => setRank(event.target.value)}><option value="">すべて</option>{["S","A","B","C","D"].map(value=><option key={value}>{value}</option>)}</select></Field>
      <Field label="並び順"><select value={sort} onChange={event => setSort(event.target.value)}><option value="team">チーム順</option><option value="score">得点の高い順</option></select></Field></div>}
    {people.length ? people.map(({view,person}) => <ResultTable key={person.studentId} people={[person]} team={view.teamName}/>) :
      <Empty title="条件に合う評価がありません"/>}</Panel>
  </>;
}
