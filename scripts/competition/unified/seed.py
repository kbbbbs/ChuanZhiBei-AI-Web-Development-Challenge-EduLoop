"""Compile a private, insert-only H2 scene from course content and the existing demo profiles."""
from pathlib import Path
import argparse
import json
import re

RES = Path(__file__).resolve().parents[3] / 'ai-learning-backend/src/main/resources'
CHAPTERS = ['人工智能概述','搜索与问题求解','知识表示与推理','机器学习','神经网络与深度学习','自然语言处理','计算机视觉','大语言模型与智能体']
# title, goal, explanation, worked observation, check
LESSONS = [
('智能任务与应用','识别输入、输出和错误的代价','把真实问题写成系统能接收的数据和应交付的结果。先说清决策交给谁，再选择技术。','图书馆收到一张破损封面的照片。检测破损区域能帮助修复员定位，给照片分为完好或破损只能初筛。','漏检与误报分别会增加谁的工作量？'),
('数据、模型与评价','用基线解释准确率','模型从训练样本中学习规律，保留的测试样本用来检查它在新数据上的表现。测试样本不参与调参。','100 本书里有 95 本完好。全部判为完好也有 95% 准确率，却漏掉所有需要修复的书。','为破损书补充一项评价指标，并说明理由。'),
('状态空间和路径','把路线表示成搜索问题','节点表示当前位置，边记录可行移动和代价。路径总代价由沿途边权相加得到。','从 A 到 D，直达代价 7，经 B 的两段分别为 2、3。少走一步的方案多花了 2。','若新增代价 1 的 B 到 C 和代价 1 的 C 到 D，最低代价如何变化？'),
('搜索策略比较','区分步数最少与代价最小','广度优先按深度展开。一致代价搜索先处理累计代价小的候选路径，非负边权下在目标出队时确定最优代价。','A 到 D 有直达边 7 和经 B 的 2+3。按层会先找到直达边，按代价则会继续探索 B。','什么条件下可以用步数代表代价？'),
('实体、关系和规则','抽取可检查的知识关系','用主语、谓语、宾语记录事实。为每条事实保留出处，避免把推断当作材料中的明示关系。','“搜索策略包括广度优先搜索”可表示为“广度优先搜索 — 属于 → 搜索策略”。','仅凭这句话能否推出广度优先总是最省代价？'),
('推理与证据','检验规则成立的前提','把结论拆成证据和推理规则。前提缺失时应说明还缺什么。','规则为每条边代价相同时，最少边数路径也是最小代价路径。图中若有边权 2 和 7，不能直接套用这条规则。','选一条知识图谱关系，能在讲义哪一句找到证据？'),
('目标函数、梯度与更新','计算梯度并写出一次更新','令目标函数 f(x)=x²，梯度为 2x。沿梯度反方向更新，得到 x′ = x − η·2x = (1 − 2η)x。学习率 η 控制步长。','取 x = 3，η = 0.25。梯度为 6，更新后 x′ = 1.5。损失由 9 变成 2.25。','若学习率保持不变，第二步的参数与损失各是多少？'),
('学习率与收敛 · 实验导读','在相同初始条件下观察学习率对训练轨迹的影响','沿用上一课的目标函数 f(x)=x²。固定起点 x₀ = −4，分别选择学习率 0.75 和 1.5，每次只走两步。','先画一个三列记录表，依次写下步数、参数 x 与损失 f(x)。第 0 步填入 0、−4、16。暂不计算，先预测两条轨迹。','若第一步跨过零点，能否立即判定发散？你还想观察哪个量？'),
('感知机与激活函数','解释一次线性打分与激活','先对特征加权求和，再由激活函数决定信号向后传递的形式。ReLU 把负输入变为零。','输入为 (2,1)，权重为 (1,−3)，偏置为 0。加权值是 −1，经 ReLU 输出 0。','若第二个权重改成 −1，输出为多少？'),
('训练与过拟合','从两条曲线识别泛化风险','用训练集更新参数，用验证集比较不同训练轮次。两者变化方向可能不同。','训练损失依次为 0.8、0.4、0.2，验证损失为 0.9、0.5、0.7。只看训练损失会漏掉末轮的风险。','按验证损失选模型，会保留哪一轮？'),
('表示与相似度','解释向量方向与文本相似度','把词语出现次数写成向量。余弦相似度比较方向，数值不能替代对语义和语境的判断。','用“课程、实验”作两个维度，(1,1) 与 (2,2) 同向，余弦为 1。它们的文本长度却可能不同。','两个向量方向相近，能说明两句话事实一致吗？'),
('文本分类','选择标签并检查分类错误','先定义标签边界，再把文本转成特征。抽查误分类样本有助于发现标签设计的问题。','“无法登录课程”可进入技术支持，“这门课程何时开课”可进入教学咨询。只按“课程”一词难以区分。','同时涉及两个问题的留言应如何标注？'),
('图像表示与特征','理解局部特征从何而来','灰度图可表示为像素矩阵。相邻亮度变化可作为边缘线索，单个边缘未必能说明物体类别。','一行像素为 10、12、185、190，相邻差值为 2、173、5。中间位置变化最大。','所有像素同时增加 5，差值会改变吗？'),
('分类与识别误差','区分单张预测与总体表现','单张图像得到类别打分。评估系统还要统计测试集中各类别预测正确和错误的数量。','10 张破损图像识别出 8 张，还有 2 张漏检。该类召回率为 80%。','还缺哪些信息才能计算整体准确率？'),
('检索与来源核验','辨认回答中的出处与推断','检索先定位相关片段，再把问题和证据交给模型。核验时回到原件检查限定条件。','若原文只写“训练损失下降”，回答声称“测试误差下降”就缺少测试证据。','查一条课程问答，哪些词决定结论的适用范围？'),
('工具使用与人工确认','划分读取与修改的授权范围','智能体可组合检索、生成和检查工具。改变学生可见内容前须由有权限的教师确认范围。','同一节课面向两个教学班。教师只选择一班发布后，应分别核对两个班看到的版本。','设计一项确认动作，防止把草稿直接开放给所有学生。')]


def build(small=False):
    lines = []

    def insert(table, cols, *values):
        def quote(v):
            return "'" + v.replace("'", "''") + "'" if isinstance(v,str) else str(v)
        assert len(cols.split(',')) == len(values)
        lines.append(f"INSERT INTO t_{table} ({cols}) SELECT {','.join(map(quote,values))} WHERE NOT EXISTS (SELECT 1 FROM t_{table} WHERE id={values[0]});")

    # Match the local demo profile without embedding credentials here.
    seed = (RES/'contest-demo-seed.sql').read_text(encoding='utf-8')
    def account(uid, login, name, role):
        profile = 'teacher' if role == 2 else 'student'
        verifier = re.search(r"SELECT \d+,\s*'" + profile + r"',\s*'([^']+)'", seed)[1]
        insert('user','id,username,password,nickname,email,status',uid,login,verifier,name,f'{login}@example.invalid',1)
        insert('user_role','id,user_id,role_id',uid,uid,role)

    account(1003901,'teacher','林老师',2)
    insert('course','id,category_id,teacher_id,title,description,teacher,difficulty,status,student_count,setup_stage',1005911,5,1003901,'人工智能基础','从搜索和知识表示出发，用可验证的实验理解模型学习，最后尝试检索与智能体工具。8 章 · 16 学时','林老师','beginner',1,2 if small else 16,'COMPLETED')
    for idx, title in enumerate(CHAPTERS,1):
        insert('chapter','id,course_id,title,sort_order,status',1006000+idx,1005911,title,idx,1)
    for i,(name,goal,note,example,check) in enumerate(LESSONS):
        chapter, part = divmod(i,2)
        title = f'{chapter+1}.{part+1} {name}'
        md = f'# {title}\n\n**本节目标**　{goal}。\n\n## 理解概念\n\n{note}\n\n## 试一试\n\n{example}\n\n## 自检\n\n{check}'
        insert('lesson','id,chapter_id,title,resource_type,content,duration,sort_order,status',1006101+i,1006001+chapter,title,'markdown',md,2700,part+1,1)
    for b, label in enumerate(['一班','二班']):
        cid = 1005931 + b
        insert('teaching_class','id,course_id,teacher_id,class_name,semester,description,status,course_open',cid,1005911,1003901,'人工智能基础 · '+label,'2026 秋季','合成教学场景',1,True)
        for n in range(1,2 if small else 9):
            code = 'AB'[b]+f'{n:02}'
            uid = 1003902 if code=='A01' else (1005920,1005940)[b]+n
            account(uid,f'student{b*(1 if small else 8)+n}',code+' 同学',1)
            pos = b*8+n
            insert('class_student','id,class_id,student_id,status',1006200+pos,cid,uid,1)
            for j in range(1,7 if n in (5,7) else 8):
                insert('learning_progress','id,class_id,student_id,lesson_id,progress,learned_seconds,last_position,last_learn_time',1006300+pos*10+j,cid,uid,1006100+j,100,2700,2700,f'2026-10-{j*3:02} 15:{10+pos}:00')
    return '\n'.join(lines)+'\n'


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('directory', type=Path)
    parser.add_argument('--probe', action='store_true')
    args = parser.parse_args()
    # Keep base roles, agent, categories and admin only. No unrelated sample accounts.
    base = (RES/'contest-demo-seed.sql').read_text(encoding='utf-8')
    base = '\n'.join(line for line in base.splitlines() if not (line.startswith("INSERT INTO `t_user") and re.search('SELECT [23],',line)))
    (args.directory/'scene.sql').write_text(base+'\n'+build(args.probe),encoding='utf-8')
    # Seed generation does not rename existing users on restart.
    if not (args.directory/'data/academy.mv.db').exists():
        marker = {'version': 2, 'students': 2 if args.probe else 16}
        (args.directory/'demo-accounts-v2.json').write_text(json.dumps(marker)+'\n', encoding='utf8')
