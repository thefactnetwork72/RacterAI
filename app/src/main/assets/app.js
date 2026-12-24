const $=id=>document.getElementById(id);
const pages=["chat","video","settings","about"];
let history=[];
let avatarLoadTimer=null;
function showPage(name){
  pages.forEach(p=>$(p+"Page").classList.toggle("hidden",p!==name));
  $("menu").classList.add("hidden");
  if(name==="video"){
    clearTimeout(avatarLoadTimer);
    avatarLoadTimer=setTimeout(()=>{
      if(window.loadRacterAvatar) window.loadRacterAvatar("models/character.glb");
      else $("avatarStatus").textContent="FILAMENT_RUNTIME_MISSING: SceneView script is unavailable.";
    },250);
  }else if(window.disposeRacterAvatar){
    window.disposeRacterAvatar();
  }
}
function loadSettings(){ $("apiKey").value=localStorage.getItem("cohereKey")||"";$("personality").value=localStorage.getItem("personality")||"";$("imagePrompt").value=localStorage.getItem("imagePrompt")||"";$("pollinationsEnabled").checked=localStorage.getItem("pollinationsEnabled")!=="false"}
function addBubble(text,who){const el=document.createElement("div");el.className="bubble "+who;el.textContent=text;$("messages").appendChild(el);$("messages").scrollTop=$("messages").scrollHeight;return el}
async function cohere(messages,system){const key=localStorage.getItem("cohereKey");if(!key)throw new Error("Add your Cohere API key in Settings first.");const response=await fetch("https://api.cohere.com/v2/chat",{method:"POST",headers:{"Authorization":"Bearer "+key,"Content-Type":"application/json"},body:JSON.stringify({model:"command-a-03-2025",messages:[{role:"system",content:system},...messages.map(m=>({role:m.role,content:m.content}))]})});if(!response.ok)throw new Error("Cohere request failed ("+response.status+"). Check your API key and connection.");const data=await response.json();return data.message?.content?.map(x=>x.text||"").join("")||"I couldn't generate a response."}
async function makeImage(conversation){if(!$("pollinationsEnabled").checked)return;const custom=localStorage.getItem("imagePrompt")||"";let concise;try{concise=await cohere([{role:"user",content:"Create one concise image-generation prompt (maximum 35 words) based on this conversation. Include the following custom visual direction when relevant: "+custom+"\nConversation: "+conversation}], "Return only a visual image prompt. No explanations, no text overlays unless explicitly requested.");}catch(e){$("imageResult").classList.remove("hidden");$("imageResult").textContent="Image prompt unavailable: "+e.message;return}
const prompt=[concise,custom].filter(Boolean).join(", ");const url="https://image.pollinations.ai/prompt/"+encodeURIComponent(prompt)+"?width=1024&height=1024&nologo=true";const img=document.createElement("img");img.alt="Generated image";img.loading="lazy";img.src=url;$("imageResult").replaceChildren(img);$("imageResult").classList.remove("hidden");}
async function send(){const text=$("messageInput").value.trim();if(!text)return;$("messageInput").value="";$("messageInput").style.height="auto";addBubble(text,"user");history.push({role:"user",content:text});$("sendBtn").disabled=true;try{const reply=await cohere(history,localStorage.getItem("personality")||"You are RacterAI, a helpful, friendly AI assistant. Reply clearly and naturally.");history.push({role:"assistant",content:reply});addBubble(reply,"assistant");if(/\b(image|picture|illustration|draw|generate|visual|photo)\b/i.test(text))await makeImage(history.slice(-6).map(m=>m.role+": "+m.content).join("\n"));}catch(e){addBubble(e.message,"assistant")}finally{$("sendBtn").disabled=false}}
$("menuBtn").onclick=()=>$("menu").classList.toggle("hidden");
$("menu").addEventListener("click",e=>{const p=e.target.dataset.page;if(p)showPage(p)});
document.querySelectorAll("[data-page]").forEach(b=>b.addEventListener("click",()=>showPage(b.dataset.page)));
$("videoBtn").onclick=()=>showPage("video");$("endCallBtn").onclick=()=>showPage("chat");
$("exitBtn").onclick=()=>{if(window.RacterNative&&window.RacterNative.exitApp)window.RacterNative.exitApp();else window.close()};
$("composer").addEventListener("submit",e=>{e.preventDefault();send()});
$("messageInput").addEventListener("keydown",e=>{if(e.key==="Enter"&&!e.shiftKey){e.preventDefault();send()}});
$("messageInput").addEventListener("input",e=>{e.target.style.height="auto";e.target.style.height=Math.min(e.target.scrollHeight,130)+"px"});
$("saveSettings").onclick=()=>{localStorage.setItem("cohereKey",$("apiKey").value.trim());localStorage.setItem("personality",$("personality").value.trim());localStorage.setItem("imagePrompt",$("imagePrompt").value.trim());localStorage.setItem("pollinationsEnabled",String($("pollinationsEnabled").checked));$("settingsStatus").textContent="Settings saved on this device."};
$("micBtn").onclick=()=>addBubble("Voice input will be added in a later build.","assistant");
$("speakerBtn").onclick=()=>addBubble("Audio output will be added in a later build.","assistant");
loadSettings();