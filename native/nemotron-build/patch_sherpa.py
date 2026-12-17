"""Apply to freshly unpacked sherpa-onnx v2.0.4. No changes to the public C ABI.
Codeload SHA256 f3688e5c97c6f2bf8cfd2bcfb4740005373a281054663162c52b026eebca2de1
"""
import sys
from pathlib import Path
src=Path(sys.argv[1])/'sherpa-onnx/csrc'
def before(filename,marker,extra):
    path=src/filename
    s=path.read_text()
    if extra in s:return
    if s.count(marker)!=1:raise ValueError(filename+' '+marker)
    path.write_text(s.replace(marker,extra+marker))
before('online-recognizer.h','  std::string AsJsonString() const;', '  std::string subnote_paths;\n')
before('online-recognizer.cc','  os << "\\"is_eof\\": "',r'''  if (!subnote_paths.empty())
    os << "\"nbest\": [" << subnote_paths << "], ";
''')
before('online-recognizer-transducer-nemo-impl.h','    r.text = ApplyInverseTextNormalization',r'''    // Expose actual surviving transducer paths, never a second decode.
    if (s->GetOptionInt("subnote_nbest", 0) && decoder_result.hyps.Size() > 1) {
      auto paths = decoder_result.hyps.GetTopK(4, false);
      std::ostringstream json;
      bool first = true;
      for (const auto &h : paths) {
        const auto gap = paths.front().TotalLogProb() - h.TotalLogProb();
        if (h.ys == decoder_result.tokens || !(gap >= 0 && gap <= 1.5)) continue;
        OnlineTransducerDecoderResult other;
        other.tokens = h.ys;
        other.timestamps = h.timestamps;
        other.ys_probs = h.ys_probs;
        other.num_trailing_blanks = h.num_trailing_blanks;
        auto alt = Convert(other, symbol_table_, frame_shift_ms, subsampling_factor,
                           s->GetCurrentSegment(), s->GetNumFramesSinceStart());
        if (alt.text == r.text || alt.text.empty()) continue;
        if (!first) json << ",";
        first = false;
        json << "{\"gap\":" << gap << ",\"path\":" << alt.AsJsonString() << "}";
      }
      r.subnote_paths = json.str();
    }
''')
