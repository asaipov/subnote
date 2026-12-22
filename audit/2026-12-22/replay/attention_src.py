from pathlib import Path

src=Path('native/opus.cpp').read_text()
src=src.replace('options.beam_size = 2;', 'options.beam_size = 2;\n        options.return_attention = true;')
pos='auto &pieces = result[0].hypotheses.front();'
assert src.count(pos)==1
src=src.replace(pos, pos+r"""
                    size_t rows = 0, full = 0, special = 0;
                    if (result[0].has_attention()) {
                        for (const auto& vector : result[0].attention.front()) {
                            ++rows;
                            if (vector.size() != tokens.size()) continue;
                            ++full;
                            auto top = std::max_element(vector.begin(),vector.end());
                            if (top + 1 == vector.end() || (source != "ko" && top == vector.begin()))
                                ++special;
                        }
                    }
                    std::cout << tokens.size() << "\t" << pieces.size() << "\t" << rows
                              << "\t" << full << "\t" << special << "\t";""")
Path(__file__).with_name('attention.cpp').write_text(src)
