// Local, line-delimited UTF-8. One response per request, empty on failure.
// The caller supplies one short, whitespace-normalized segment at a time.
#include <ctranslate2/translator.h>
#include <sentencepiece_processor.h>
#include <algorithm>
#include <iostream>
#include <string>
#include <vector>

#include <cstdlib>
#include <cctype>
#include <cmath>
#include <sstream>

// Map SentencePiece byte offsets back to whitespace-delimited word positions.
// Standalone whitespace, punctuation and language/EOS symbols cast no votes.
static std::vector<int> positions(const sentencepiece::ImmutableSentencePieceText& encoded,
                                  const std::string& line) {
    std::vector<int> pos(line.size(), -1), result;
    int word = -1;
    for (size_t i = 0; i < line.size(); ++i) {
        if (line[i] == ' ') continue;
        if (i == 0 || line[i-1] == ' ') ++word;
        if (!std::ispunct(static_cast<unsigned char>(line[i]))) pos[i] = word;
    }
    for (const auto& piece : encoded.pieces()) {
        int owner = -1;
        if (piece.end() > line.size() || piece.begin() > piece.end()) return {};
        for (size_t i = piece.begin(); i < piece.end(); ++i) {
            if (pos[i] < 0) continue;
            if (owner >= 0 && owner != pos[i]) return {};
            owner = pos[i];
        }
        result.push_back(owner);
    }
    return result;
}

// Compact, optional suffix. Emit source index, target index, fraction of
// non-special attention and absolute weight in thousandths. Both indices
// are zero-based. The attention scores are not calibrated probabilities.
static std::string links(const std::vector<int>& src, const std::vector<int>& tgt,
                         size_t prefix, const std::vector<std::vector<float>>& matrix) {
    if (src.empty() || tgt.empty() || matrix.size() != tgt.size()) return "";
    const int ns = *std::max_element(src.begin(),src.end()) + 1;
    const int nt = *std::max_element(tgt.begin(),tgt.end()) + 1;
    if (!ns || !nt || ns > 512 || nt > 512) return "";
    std::vector<std::vector<double>> weights(nt,std::vector<double>(ns));
    std::vector<int> count(nt);
    for (size_t t = 0; t < tgt.size(); ++t) {
        if (matrix[t].size() != src.size()+prefix+1) return "";
        if (tgt[t] < 0) continue;
        ++count[tgt[t]];
        for (size_t s = 0; s < src.size(); ++s) {
            if (src[s] < 0) continue;
            const float m = matrix[t][prefix+s];
            if (!std::isfinite(m) || m < 0 || m > 1) return "";
            weights[tgt[t]][src[s]] += m;
        }
    }
    std::ostringstream result;
    for (int t = 0; t < nt; ++t) {
        if (!count[t]) continue;
        const auto& row = weights[t];
        double sum = 0;
        for (double w : row) sum += w;
        if (sum <= 0) continue;
        auto top = std::max_element(row.begin(),row.end());
        result << (top-row.begin()) << ',' << t << ',' << std::lround(1000*(*top)/sum)
               << ',' << std::lround(1000*(*top)/count[t]) << ';';
    }
    return result.str();
}

int main(int argc, char **argv) {
    if (argc != 3) return 2;
    try {
        const std::string dir(argv[1]);
        const std::string source(argv[2]);
        if (source != "en" && source != "de" && source != "ko") return 2;
        sentencepiece::SentencePieceProcessor src, tgt;
        if (!src.Load(dir + "/source.spm").ok() || !tgt.Load(dir + "/target.spm").ok()) return 3;
        ctranslate2::ReplicaPoolConfig pool;
        pool.num_threads_per_replica = 2;
        ctranslate2::Translator model(dir, ctranslate2::Device::CPU,
            ctranslate2::ComputeType::INT8, {0}, false, pool);
        ctranslate2::TranslationOptions options;
        options.beam_size = 2;
        options.max_input_length = 512;
        options.disable_unk = true;
        const bool align = std::getenv("SUBNOTE_WORD_LINKS") != nullptr;
        std::string line;
        while (std::getline(std::cin, line)) {
            std::string answer, alignment;
            options.return_attention = align && line.find(' ') != std::string::npos;
            std::vector<std::string> tokens;
            if (!line.empty() && line.size() <= 1000 && src.Encode(line, &tokens).ok() &&
                !tokens.empty() && tokens.size() <= 510) {
                if (source != "ko") tokens.insert(tokens.begin(), ">>rus<<");
                tokens.emplace_back("</s>");
                options.max_decoding_length = std::min<size_t>(510, tokens.size() * 4 + 24);
                auto result = model.translate_batch({tokens}, options);
                if (!result.empty() && !result[0].hypotheses.empty()) {
                    auto &pieces = result[0].hypotheses.front();
                    if (pieces.size() >= options.max_decoding_length || !tgt.Decode(pieces, &answer).ok())
                        answer.clear();
                    else if (options.return_attention && result[0].has_attention() && !result[0].attention.empty()) {
                        const auto source_pos = positions(src.EncodeAsImmutableProto(line), line);
                        const auto target_pos = positions(tgt.DecodePiecesAsImmutableProto(pieces), answer);
                        alignment = links(source_pos, target_pos, source == "ko" ? 0 : 1,
                                          result[0].attention.front());
                    }
                }
            }
            std::replace(answer.begin(), answer.end(), '\n', ' ');
            std::replace(answer.begin(), answer.end(), '\r', ' ');
            std::replace(answer.begin(), answer.end(), '\t', ' ');
            std::cout << answer;
            if (!answer.empty() && !alignment.empty()) std::cout << "\t@a1:" << alignment;
            std::cout << std::endl;
        }
    } catch (const std::exception& e) {
        std::cerr << "OPUS-MT: " << e.what() << std::endl;
        return 4;
    }
}
