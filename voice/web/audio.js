// Downmix happens at the input. Average samples in each 16 kHz output interval.
class Capture extends AudioWorkletProcessor {
  constructor() {
    super()
    this.block=new Int16Array(320)
    this.count=this.acc=this.sum=this.n=0
  }
  process(inputs) {
    const samples=inputs[0]?.[0]
    if(!samples) return true
    for(const x of samples) {
      this.sum+=x
      this.n++
      this.acc+=16000
      if(this.acc>=sampleRate) {
        this.acc-=sampleRate
        this.block[this.count++]=Math.max(-32768,Math.min(32767,this.sum/this.n*32767))
        this.sum=this.n=0
        if(this.count===320) {
          this.port.postMessage(this.block.buffer,[this.block.buffer])
          this.block=new Int16Array(320)
          this.count=0
        }
      }
    }
    return true
  }
}
registerProcessor('voice-capture',Capture)
